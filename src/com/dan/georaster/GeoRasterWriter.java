package com.dan.georaster;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.sql.CallableStatement;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Types;
import java.util.ArrayList;
import java.util.BitSet;
import java.util.List;
import java.util.Locale;
import java.util.function.BooleanSupplier;
import java.util.function.DoubleConsumer;
import java.util.zip.Deflater;

import com.dan.geotiff.CellType;
import com.dan.geotiff.GeoTiffException;
import com.dan.geotiff.GeoTiffWriter;

/**
 * Schreibt einen Rasterinhalt als GeoRaster in eine Tabelle des angemeldeten Benutzers. Der Inhalt ist derselbe wie beim
 * GeoTIFF-Export ({@link GeoTiffWriter}): Bänder, Zahlentyp, Lage, NoData, Farbtabelle, Namen und Einheiten.
 * <p>
 * Der Weg ist der, den Oracle für fremde Lader vorsieht: Zeile mit {@code SDO_GEOR.init} anlegen, Metadaten mit
 * {@code SDO_GEOR.createTemplate}, die Blöcke selbst in die Rasterdatentabelle (big-endian, BSQ, aufgefüllt), danach
 * Lage, NoData, Namen und Farbtabelle über die Befehle von {@code SDO_GEOR}, die Pyramide rechnet Oracle. Zum Schluss muss
 * {@code SDO_GEOR.validateGeoRaster} zustimmen; erst dann wird festgeschrieben. Abgebrochen oder gescheitert bleibt nichts
 * zurück.
 */
public final class GeoRasterWriter {

    public enum Compression {
        NONE("Ohne"), DEFLATE("Deflate");

        private final String label;

        Compression(String label) {
            this.label = label;
        }

        @Override
        public String toString() { return label; }
    }

    /**
     * @param table   Tabelle des Programms, etwa {@code GTS_RASTER}; Rasterdatentabelle, Sequence und Trigger heißen danach
     * @param name    Name des Rasters, etwa der Ebene
     * @param origin  woher es stammt, etwa Datei und Rechenweg
     * @param block   Kantenlänge der Blöcke
     * @param pyramid {@code true}: Oracle rechnet die Pyramide
     */
    public record Settings(String table, String name, String origin, Compression compression, int block, boolean pyramid) {

        public Settings {
            if (table == null || !table.matches("[A-Z][A-Z0-9_]{0,99}")) {
                throw new IllegalArgumentException("Unzulässiger Tabellenname: " + table);
            }
            if (block < 16 || block > 4096) {
                throw new IllegalArgumentException("Blöcke zwischen 16 und 4096 Zellen");
            }
            name = name == null || name.isBlank() ? "Raster" : name.strip();
            origin = origin == null ? "" : origin.strip();
        }

        public String rdt() { return table + "_RDT"; }
    }

    /** Die Tabelle, in die das Programm schreibt. */
    public static final String TABLE = "GTS_RASTER";

    /** Ganzzahlen bis hierher sind in 64-Bit-Kommazahlen genau. */
    private static final double EXACT = 0x1p53;

    private final GeoTiffWriter content;
    private final List<String> warnings = new ArrayList<>();
    private String diagnosis = "";
    private GeoRasterInfo.Depth depth;
    private Double noData;

    /** @param content was geschrieben wird, wie für eine GeoTIFF-Datei eingestellt */
    public GeoRasterWriter(GeoTiffWriter content) {
        this.content = content;
    }

    /** Was beim letzten Schreiben nicht ganz ging, je ein Satz; sonst leer. */
    public List<String> getWarnings() { return List.copyOf(warnings); }

    // ------------------------------------------------------------------ Tabellen

    /**
     * Legt Tabelle, Rasterdatentabelle, Sequence und Trigger an, wenn es die Tabelle noch nicht gibt. Die Nummer kommt
     * aus der Sequence über einen Trigger; den Trigger von GeoRaster legt Oracle selbst an.
     *
     * @return {@code true}, wenn neu angelegt
     */
    public static boolean ensureTable(Connection con, String table) throws SQLException {
        new Settings(table, "", "", Compression.NONE, 512, false); // prüft den Namen
        try (PreparedStatement ps = con.prepareStatement("SELECT COUNT(*) FROM user_tables WHERE table_name = ?")) {
            ps.setString(1, table);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next() && rs.getInt(1) > 0) {
                    return false;
                }
            }
        }
        String t = GeoRasterKey.quote(table);
        try (Statement st = con.createStatement()) {
            st.execute("CREATE TABLE " + t + " (ID NUMBER PRIMARY KEY, NAME VARCHAR2(200) NOT NULL, QUELLE VARCHAR2(1000),"
                    + " EINHEITEN VARCHAR2(1000), ERSTELLT TIMESTAMP DEFAULT SYSTIMESTAMP NOT NULL, RASTER SDO_GEORASTER)");
            st.execute("CREATE TABLE " + GeoRasterKey.quote(table + "_RDT") + " OF SDO_RASTER (PRIMARY KEY (rasterID, pyramidLevel,"
                    + " bandBlockNumber, rowBlockNumber, columnBlockNumber)) LOB (rasterBlock) STORE AS SECUREFILE (NOCACHE)");
            st.execute("CREATE SEQUENCE " + GeoRasterKey.quote(table + "_SEQ"));
            st.execute("CREATE OR REPLACE TRIGGER " + GeoRasterKey.quote(table + "_BI") + " BEFORE INSERT ON " + t
                    + " FOR EACH ROW WHEN (new.ID IS NULL) BEGIN :new.ID := " + GeoRasterKey.quote(table + "_SEQ") + ".NEXTVAL; END;");
        }
        try (PreparedStatement ps = con.prepareStatement("SELECT COUNT(*) FROM user_triggers WHERE table_name = ? AND trigger_name LIKE 'GRDMLTR%'")) {
            ps.setString(1, table);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next() && rs.getInt(1) == 0) {
                    try (CallableStatement cs = con.prepareCall("BEGIN SDO_GEOR_UTL.createDMLTrigger(?, 'RASTER'); END;")) {
                        cs.setString(1, table);
                        cs.execute();
                    }
                }
            }
        }
        return true;
    }

    /** Entfernt Tabelle, Rasterdatentabelle und Sequence; für Prüfläufe. Was es nicht gibt, wird übergangen. */
    public static void dropTable(Connection con, String table) throws SQLException {
        new Settings(table, "", "", Compression.NONE, 512, false);
        try (Statement st = con.createStatement()) {
            for (String sql : new String[] {"DROP TABLE " + GeoRasterKey.quote(table) + " PURGE", "DROP TABLE " + GeoRasterKey.quote(table + "_RDT") + " PURGE",
                "DROP SEQUENCE " + GeoRasterKey.quote(table + "_SEQ")}) {
                try {
                    st.execute(sql);
                } catch (SQLException ex) {
                    if (ex.getErrorCode() != 942 && ex.getErrorCode() != 2289) {
                        throw ex;
                    }
                }
            }
        }
    }

    // ------------------------------------------------------------------ Schreiben

    /**
     * Schreibt das Raster. Die Tabelle wird bei Bedarf angelegt.
     *
     * @param profile Name des Profils für die zurückgegebene Kennung
     * @return die Kennung des neuen GeoRasters, oder {@code null}, wenn abgebrochen
     * @throws GeoTiffException mit dem Grund, wenn Oracle das Raster nicht annimmt
     */
    public GeoRasterKey write(Connection con, String profile, Settings s, BooleanSupplier cancelled, DoubleConsumer progress) throws IOException {
        warnings.clear();
        CellType type = content.getCellType();
        if (type.isComplex()) {
            throw new GeoTiffException("Komplexe Zahlen lassen sich nicht als GeoRaster ablegen");
        }
        depth = GeoRasterInfo.Depth.holding(type);
        noData = content.getNoData() != null && !content.getNoData().isNaN() ? content.getNoData() : null;
        if (type.bits() == 64 && type.isInteger()) {
            warnings.add("GeoRaster kennt keine 64-Bit-Ganzzahlen; die Werte stehen als 64-Bit-Kommazahlen darin");
        } else if (type.kind() == CellType.Kind.FLOAT && type.bits() == 16) {
            warnings.add("GeoRaster kennt keine 16-Bit-Kommazahlen; die Werte stehen unverändert als 32-Bit-Kommazahlen darin");
        }
        if (noData == null && content.hasMask() && depth != GeoRasterInfo.Depth.F32 && depth != GeoRasterInfo.Depth.F64) {
            chooseNoData(cancelled);
            if (cancelled.getAsBoolean()) {
                return null;
            }
        }
        boolean auto = true;
        try {
            auto = con.getAutoCommit();
            ensureTable(con, s.table());
            con.setAutoCommit(false);
            try {
                GeoRasterKey key = writeRaster(con, profile, s, cancelled, progress);
                if (key == null) {
                    con.rollback();
                    return null;
                }
                con.commit();
                return key;
            } catch (SQLException | IOException | RuntimeException | Error ex) {
                rollback(con, ex);
                throw ex;
            }
        } catch (SQLException ex) {
            throw new GeoTiffException("Oracle hat das GeoRaster nicht angenommen: " + ex.getMessage().strip(), ex);
        } finally {
            try {
                con.setAutoCommit(auto);
            } catch (SQLException ex) {
                // die Verbindung ist ohnehin verloren
            }
        }
    }

    /** Nimmt alles zurück; scheitert auch das, bleibt der erste Fehler der gemeldete. */
    private static void rollback(Connection con, Throwable first) {
        try {
            con.rollback();
        } catch (SQLException ex) {
            first.addSuppressed(ex);
        }
    }

    /**
     * Ganzzahlen mit Maske: Ein Wert, der im Raster nicht vorkommt, wird zu NoData. Am liebsten eine Grenze des Typs, sonst
     * der freie Wert, der ihr am nächsten liegt. Typen bis 16 Bit werden ganz durchsucht, breitere an beiden Rändern auf je
     * 65 536 Werte. Ist dort nichts frei, wird der Typ breiter, und dessen Grenze ist sicher frei.
     */
    private void chooseNoData(BooleanSupplier cancelled) throws IOException {
        CellType t = depth.cellType();
        long lo = (long) t.min();
        long hi = (long) t.max();
        int window = (int) Math.min(hi - lo + 1, 1 << 16);
        BitSet low = new BitSet(window);
        BitSet high = new BitSet(window);
        int w = content.getWidth();
        int h = content.getHeight();
        int step = Math.max(1, Math.min(h, (4 << 20) / w));
        double[] v = new double[step * w];
        for (int y = 0; y < h && !cancelled.getAsBoolean(); y += step) {
            int n = Math.min(step, h - y);
            for (int b = 0; b < content.getBandCount(); b++) {
                content.getSource().read(b, y, n, v);
                for (int i = 0; i < n * w; i++) {
                    if (v[i] == v[i]) {
                        long k = (long) v[i];
                        if (k - lo < window) {
                            low.set((int) (k - lo));
                        }
                        if (hi - k < window) {
                            high.set((int) (hi - k));
                        }
                    }
                }
            }
        }
        int fromLow = low.nextClearBit(0);
        int fromHigh = high.nextClearBit(0);
        if (fromLow < window && fromLow <= fromHigh) {
            noData = (double) (lo + fromLow);
        } else if (fromHigh < window) {
            noData = (double) (hi - fromHigh);
        } else {
            GeoRasterInfo.Depth wider = switch (depth) {
                case U8, S8 -> GeoRasterInfo.Depth.S16;
                case U16, S16 -> GeoRasterInfo.Depth.S32;
                default -> GeoRasterInfo.Depth.F64;
            };
            warnings.add((window == hi - lo + 1 ? "Jeder Wert des Typs " + depth.text() + " kommt vor"
                    : "Die je 65 536 Werte an beiden Rändern des Typs " + depth.text() + " kommen alle vor")
                    + "; für die leeren Zellen ist das Raster als " + wider.text() + " abgelegt");
            depth = wider;
            noData = wider == GeoRasterInfo.Depth.F64 ? null : wider.cellType().min();
        }
    }

    private GeoRasterKey writeRaster(Connection con, String profile, Settings s, BooleanSupplier cancelled, DoubleConsumer progress)
            throws SQLException, IOException {
        String t = GeoRasterKey.quote(s.table());
        long id;
        try (PreparedStatement ps = con.prepareStatement("INSERT INTO " + t + " (NAME, QUELLE, EINHEITEN, RASTER) VALUES (?, ?, ?, SDO_GEOR.init(?))",
                new String[] {"ID"})) {
            ps.setString(1, cut(s.name(), 200));
            ps.setString(2, cut(s.origin(), 1000));
            ps.setString(3, cut(units(), 1000));
            ps.setString(4, s.rdt());
            ps.executeUpdate();
            try (ResultSet rs = ps.getGeneratedKeys()) {
                if (!rs.next()) {
                    throw new GeoTiffException("Oracle hat keine Nummer für das neue GeoRaster vergeben");
                }
                id = rs.getLong(1);
            }
        }
        long rasterId;
        try (PreparedStatement ps = con.prepareStatement("SELECT t.\"RASTER\".rasterID FROM " + t + " t WHERE t.\"ID\" = ?")) {
            ps.setLong(1, id);
            try (ResultSet rs = ps.executeQuery()) {
                rs.next();
                rasterId = rs.getLong(1);
            }
        }
        int rows = content.getHeight();
        int cols = content.getWidth();
        int bands = content.getBandCount();
        int br = Math.min(s.block(), rows);
        int bc = Math.min(s.block(), cols);
        String spec = String.format(Locale.ROOT, bands == 1
                ? "dimSize=(%d,%d) cellDepth=%s interleaving=BSQ blocking=TRUE blockSize=(%d,%d) compression=%s"
                : "dimSize=(%d,%d,%d) cellDepth=%s interleaving=BSQ blocking=TRUE blockSize=(%d,%d,1) compression=%s",
                bands == 1 ? new Object[] {rows, cols, depth.text(), br, bc, s.compression().name()}
                        : new Object[] {rows, cols, bands, depth.text(), br, bc, s.compression().name()});
        try (CallableStatement cs = con.prepareCall("DECLARE gr SDO_GEORASTER; v_id NUMBER := ?; BEGIN"
                + " SELECT raster INTO gr FROM " + t + " WHERE id = v_id FOR UPDATE;"
                + " SDO_GEOR.createTemplate(gr, ?, ?);"
                + " UPDATE " + t + " SET raster = gr WHERE id = v_id; END;")) {
            cs.setLong(1, id);
            cs.setInt(2, bands == 1 ? 20001 : 21001);
            cs.setString(3, spec);
            cs.execute();
        }
        if (!blocks(con, s, rasterId, br, bc, cancelled, progress)) {
            return null;
        }
        finish(con, s, id, br, bc);
        if (progress != null) {
            progress.accept(1);
        }
        return new GeoRasterKey(profile, "", s.table(), "RASTER", s.rdt(), rasterId, s.name());
    }

    /** Schreibt die Blöcke der vollen Auflösung; {@code false}, wenn abgebrochen. */
    private boolean blocks(Connection con, Settings s, long rasterId, int br, int bc, BooleanSupplier cancelled, DoubleConsumer progress)
            throws SQLException, IOException {
        int rows = content.getHeight();
        int cols = content.getWidth();
        int bands = content.getBandCount();
        int down = (rows + br - 1) / br;
        int across = (cols + bc - 1) / bc;
        long total = (long) down * across * bands;
        long done = 0;
        int size = depth.bits() / 8;
        double fill = noData != null ? noData : 0;
        double[] strip = new double[br * cols];
        Deflater deflater = s.compression() == Compression.DEFLATE ? new Deflater(6) : null;
        try (PreparedStatement ps = con.prepareStatement("INSERT INTO " + GeoRasterKey.quote(s.rdt()) + " (rasterID, pyramidLevel, bandBlockNumber,"
                + " rowBlockNumber, columnBlockNumber, blockMBR, rasterBlock) VALUES (?, 0, ?, ?, ?, SDO_GEOMETRY(2003, NULL, NULL,"
                + " SDO_ELEM_INFO_ARRAY(1, 1003, 3), SDO_ORDINATE_ARRAY(?, ?, ?, ?)), ?)")) {
            for (int rb = 0; rb < down; rb++) {
                if (cancelled.getAsBoolean()) {
                    return false;
                }
                int n = Math.min(br, rows - rb * br);
                for (int b = 0; b < bands; b++) {
                    java.util.Arrays.fill(strip, Double.NaN);
                    content.getSource().read(b, rb * br, n, strip);
                    for (int cb = 0; cb < across; cb++) {
                        byte[] raw = new byte[br * bc * size];
                        for (int r = 0; r < br; r++) {
                            for (int c = 0; c < bc; c++) {
                                int x = cb * bc + c;
                                double v = r < n && x < cols ? strip[r * cols + x] : fill;
                                put(raw, (r * bc + c) * size, v != v ? (noData != null ? noData : v) : v);
                            }
                        }
                        byte[] stored = deflater == null ? raw : deflate(deflater, raw);
                        ps.setLong(1, rasterId);
                        ps.setInt(2, b);
                        ps.setInt(3, rb);
                        ps.setInt(4, cb);
                        ps.setInt(5, rb * br);
                        ps.setInt(6, cb * bc);
                        ps.setInt(7, rb * br + br - 1);
                        ps.setInt(8, cb * bc + bc - 1);
                        ps.setBytes(9, stored);
                        ps.executeUpdate(); // einzeln: Bündel mit BLOB-Werten hält nicht jeder Treiber durch
                        done++;
                    }
                }
                if (progress != null) {
                    progress.accept(0.85 * done / total);
                }
            }
        } finally {
            if (deflater != null) {
                deflater.end();
            }
        }
        return true;
    }

    private static byte[] deflate(Deflater d, byte[] raw) {
        d.reset();
        d.setInput(raw);
        d.finish();
        ByteArrayOutputStream out = new ByteArrayOutputStream(raw.length / 2 + 64);
        byte[] buf = new byte[1 << 16];
        while (!d.finished()) {
            int n = d.deflate(buf);
            out.write(buf, 0, n);
        }
        return out.toByteArray();
    }

    /** Ein Wert big-endian, Ganzzahlen gerundet und begrenzt wie beim GeoTIFF-Schreiben. */
    private void put(byte[] b, int at, double v) throws GeoTiffException {
        long bits;
        switch (depth) {
            case F32 -> bits = Float.floatToRawIntBits((float) v) & 0xFFFF_FFFFL;
            case F64 -> {
                if (content.getCellType().isInteger() && Math.abs(v) > EXACT) {
                    throw new GeoTiffException("Der Wert " + (long) v + " ist für ein GeoRaster zu groß; genau bleiben Ganzzahlen bis 2^53");
                }
                bits = Double.doubleToRawLongBits(v);
            }
            default -> {
                CellType t = depth.cellType();
                bits = (long) Math.max(t.min(), Math.min(t.max(), Math.floor(v + 0.5)));
            }
        }
        int size = depth.bits() / 8;
        for (int i = 0; i < size; i++) {
            b[at + i] = (byte) (bits >>> (8 * (size - 1 - i)));
        }
    }

    /** Lage, NoData, Namen, Farbtabelle, Pyramide; zum Schluss muss Oracle das Raster für gültig halten. */
    private void finish(Connection con, Settings s, long id, int br, int bc) throws SQLException, GeoTiffException {
        String t = GeoRasterKey.quote(s.table());
        // Nach jedem Schritt fragt das Programm Oracle, ob das Raster noch gültig ist: st nennt den ersten Schritt, nach dem es
        // das nicht mehr war; ein Zusatz, der es ungültig macht, wird zurückgenommen (prev) und als Hinweis gemeldet.
        // Geprüft wird nie das Objekt im Speicher, sondern seine Metadaten neu eingelesen (valid) und am Ende das gespeicherte
        // Raster. Oracle 21c meldete für das Objekt im Speicher nach georeference 13454, obwohl schemaValidate TRUE ergab;
        // gespeicherte und neu gelesene Raster mit derselben Lage hielt es für gültig.
        StringBuilder sql = new StringBuilder("DECLARE gr SDO_GEORASTER; prev SDO_GEORASTER; chk SDO_GEORASTER; v_id NUMBER := ?; w VARCHAR2(4000);"
                + " v VARCHAR2(4000); ok BOOLEAN := TRUE; st VARCHAR2(4000); sv VARCHAR2(4000); mem VARCHAR2(4000); x CLOB; xm XMLTYPE;\n"
                + "FUNCTION valid(g SDO_GEORASTER) RETURN VARCHAR2 IS c SDO_GEORASTER := g; BEGIN IF c.metadata IS NOT NULL THEN"
                + " c.metadata := XMLTYPE(c.metadata.getClobVal()); END IF; RETURN NVL(SDO_GEOR.validateGeoRaster(c), 'ohne Antwort'); END;\n"
                + "BEGIN SELECT raster INTO gr FROM ")
                .append(t).append(" WHERE id = v_id FOR UPDATE;\n");
        check(sql, "Vorlage und Blöcke");
        double[] tr = content.getTransform();
        int srid = Srid.of(con, content.getCrs());
        if (tr != null && srid > 0) {
            sql.append("SDO_GEOR.georeference(gr, ").append(srid).append(", 1, SDO_NUMBER_ARRAY(").append(num(tr[1])).append(", ")
                    .append(num(tr[2])).append(", ").append(num(tr[0])).append("), SDO_NUMBER_ARRAY(").append(num(tr[4])).append(", ")
                    .append(num(tr[5])).append(", ").append(num(tr[3])).append("));\n");            check(sql, "Lage (georeference)");
        } else if (tr != null) {
            warnings.add(content.getCrs() == null ? "Ohne Koordinatensystem trägt das GeoRaster keine Lage"
                    : "Oracle kennt das Koordinatensystem nicht unter einer Nummer; das GeoRaster trägt keine Lage");
        }
        if (noData != null) {
            sql.append("SDO_GEOR.addNODATA(gr, 0, ").append(num(noData)).append(");\n");
            check(sql, "NoData (addNODATA)");
            if (depth == GeoRasterInfo.Depth.F64 && beyond15(noData)) {
                // addNODATA legt den Wert mit 15 Stellen ab; bei 64-Bit-Zahlen trifft das sonst auch seine Nachbarn
                optional(sql, "SELECT XMLQuery('declare default element namespace \"" + GeoRasterInfo.NAMESPACE + "\"; copy $d := $m modify"
                        + " (for $v in $d/georasterMetadata/layerInfo/objectLayer/NODATA/value return replace value of node $v with $n) return $d'"
                        + " PASSING gr.metadata AS \"m\", '" + num(noData) + "' AS \"n\" RETURNING CONTENT) INTO xm FROM dual; gr.metadata := xm;",
                        "NoData mit allen Stellen");
            }
        }
        for (int b = 0; b < content.getBandCount(); b++) {
            if (!content.getDescription(b).isEmpty()) {
                optional(sql, "SDO_GEOR.setLayerID(gr, " + (b + 1) + ", '" + literal(cut(content.getDescription(b), 1000)) + "');", "Name von Band " + (b + 1));
            }
            if (content.getScale(b) != 1 || content.getOffset(b) != 0) {
                optional(sql, "SDO_GEOR.setScaling(gr, " + (b + 1) + ", SDO_NUMBER_ARRAY(" + num(content.getOffset(b)) + ", " + num(content.getScale(b))
                        + ", 1, 0));", "Skalierung von Band " + (b + 1));
            }
        }
        int[] colours = content.getColours();
        if (colours != null && content.getBandCount() == 1) {
            StringBuilder v = new StringBuilder();
            StringBuilder r = new StringBuilder();
            StringBuilder g = new StringBuilder();
            StringBuilder bl = new StringBuilder();
            StringBuilder a = new StringBuilder();
            for (int i = 0; i < colours.length; i++) {
                String sep = i > 0 ? ", " : "";
                v.append(sep).append(i);
                r.append(sep).append(colours[i] >> 16 & 0xFF);
                g.append(sep).append(colours[i] >> 8 & 0xFF);
                bl.append(sep).append(colours[i] & 0xFF);
                a.append(sep).append(255);
            }
            optional(sql, "SDO_GEOR.setColorMap(gr, 1, SDO_GEOR_COLORMAP(SDO_NUMBER_ARRAY(" + v + "), SDO_NUMBER_ARRAY(" + r + "), SDO_NUMBER_ARRAY(" + g
                    + "), SDO_NUMBER_ARRAY(" + bl + "), SDO_NUMBER_ARRAY(" + a + ")));", "Farbtabelle");
        }
        if (content.getBandCount() >= 3 && content.getPhotometric() == GeoTiffWriter.Photometric.RGB) {
            optional(sql, "SDO_GEOR.setDefaultColorLayer(gr, SDO_NUMBER_ARRAY(1, 2, 3));", "Farbbänder");
        }
        optional(sql, "SDO_GEOR.setSourceInfo(gr, 'GeoTIFF Studio');", "Herkunft");
        if (tr != null && srid > 0) {
            optional(sql, "gr.spatialExtent := SDO_GEOR.generateSpatialExtent(gr);", "Ausdehnung");
        }
        sql.append("UPDATE ").append(t).append(" SET raster = gr WHERE id = v_id;\n");
        int levels = 0;
        for (int h = content.getHeight(), w = content.getWidth(); Math.max(h, w) > Math.max(br, bc) && Math.min(h, w) > 1; h >>= 1, w >>= 1) {
            levels++;
        }
        if (s.pyramid() && levels > 0) {
            String mix = content.isClasses() || colours != null ? "NN" : "AVERAGE4";
            sql.append("SDO_GEOR.generatePyramid(gr, 'rLevel=").append(levels).append(" resampling=").append(mix).append(noData != null ? " nodata=TRUE" : "")
                    .append("');\nUPDATE ").append(t).append(" SET raster = gr WHERE id = v_id;\n");
            check(sql, "Pyramide (generatePyramid)");
        }
        sql.append("SELECT raster INTO chk FROM ").append(t).append(" WHERE id = v_id;\n"
                + "v := NVL(SDO_GEOR.validateGeoRaster(chk), 'ohne Antwort');\n"
                + "IF v <> 'TRUE' THEN mem := NVL(SDO_GEOR.validateGeoRaster(gr), 'ohne Antwort') || ', neu eingelesen ' || valid(gr);"
                + " BEGIN EXECUTE IMMEDIATE 'BEGIN :r := SDO_GEOR.schemaValidate(:g); END;' USING OUT sv, IN chk;"
                + " EXCEPTION WHEN OTHERS THEN sv := SQLERRM; END;"
                + " BEGIN x := chk.metadata.getClobVal(); EXCEPTION WHEN OTHERS THEN x := NULL; END; END IF;\n"
                + "? := v; ? := w; ? := st; ? := sv; ? := x; ? := mem; END;");
        diagnosis = "";
        try (CallableStatement cs = con.prepareCall(sql.toString())) {
            cs.setLong(1, id);
            cs.registerOutParameter(2, Types.VARCHAR);
            cs.registerOutParameter(3, Types.VARCHAR);
            cs.registerOutParameter(4, Types.VARCHAR);
            cs.registerOutParameter(5, Types.VARCHAR);
            cs.registerOutParameter(6, Types.CLOB);
            cs.registerOutParameter(7, Types.VARCHAR);
            cs.execute();
            String valid = cs.getString(2);
            String w = cs.getString(3);
            String stage = cs.getString(4);
            String schema = cs.getString(5);
            java.sql.Clob metadata = cs.getClob(6);
            String inMemory = cs.getString(7);
            if (w != null && !w.isBlank()) {
                for (String line : w.split("\n")) {
                    if (!line.isBlank()) {
                        warnings.add(line.strip());
                    }
                }
            }
            if (!"TRUE".equals(valid)) {
                String why = "Prüfung meldet " + valid + (stage != null ? ", zuerst nach dem Schritt „" + stage + "“" : "")
                        + (schema != null ? "; Schema: " + schema.strip() : "") + (inMemory != null ? "; im Speicher: " + inMemory : "");
                diagnosis = why + (metadata != null ? "\n" + metadata.getSubString(1, (int) Math.min(metadata.length(), 20_000)) : "");
                throw new GeoTiffException("Oracle hält das geschriebene GeoRaster für ungültig (" + why + ")");
            }
        }
    }

    /**
     * Ein Zusatz, ohne den das Raster trotzdem entsteht. Scheitert er oder hält Oracle das Raster danach für ungültig, gilt
     * wieder der Stand davor, und der Grund landet als Hinweis in {@link #getWarnings}.
     */
    private static void optional(StringBuilder sql, String step, String what) {
        String label = literal(what);
        sql.append("prev := gr; BEGIN ").append(step)
                .append(" IF ok THEN v := valid(gr); IF v <> 'TRUE' THEN gr := prev; w := SUBSTR(w || '")
                .append(label).append(" weggelassen, Oracle hielt das Raster damit für ungültig (' || v || ')' || CHR(10), 1, 4000); END IF; END IF;")
                .append(" EXCEPTION WHEN OTHERS THEN gr := prev; w := SUBSTR(w || '").append(label)
                .append(" ließ sich nicht setzen: ' || SQLERRM || CHR(10), 1, 4000); END;\n");
    }

    /** Ein Pflichtschritt: Ist das Raster danach nicht mehr gültig, merkt sich {@code st} diesen Schritt als den ersten. */
    private static void check(StringBuilder sql, String what) {
        sql.append("IF ok THEN v := valid(gr); IF v <> 'TRUE' THEN ok := FALSE; st := '").append(literal(what))
                .append(" (' || v || ')'; END IF; END IF;\n");
    }

    /**
     * Was Oracle zum letzten ungültigen Raster sagte: der erste Schritt, nach dem es ungültig war, die Meldung von
     * {@code SDO_GEOR.schemaValidate} und die Metadaten selbst; sonst leer.
     */
    public String getDiagnosis() { return diagnosis; }

    private String units() {
        StringBuilder sb = new StringBuilder();
        boolean any = false;
        for (int b = 0; b < content.getBandCount(); b++) {
            sb.append(b > 0 ? "|" : "").append(content.getUnit(b).replace('|', '/'));
            any |= !content.getUnit(b).isEmpty();
        }
        return any ? sb.toString() : null;
    }

    /** {@code true}, wenn eine Zahl mehr als 15 gültige Stellen braucht, um genau zu bleiben. */
    static boolean beyond15(double v) {
        if (Double.isNaN(v) || Double.isInfinite(v) || v == 0) {
            return false;
        }
        java.math.BigDecimal exact = java.math.BigDecimal.valueOf(v);
        return exact.round(new java.math.MathContext(15)).compareTo(exact) != 0;
    }

    /** Eine Zahl als PL/SQL-Literal: ganze Zahlen ohne Exponent, sonst die kürzeste Darstellung, die genau zurückführt. */
    private static String num(double v) {
        if (v == Math.rint(v) && Math.abs(v) < 0x1p63) {
            return Long.toString((long) v);
        }
        return Double.toString(v);
    }

    private static String literal(String s) {
        return s.replace("'", "''");
    }

    private static String cut(String s, int max) {
        return s == null || s.length() <= max ? s : s.substring(0, max);
    }
}
