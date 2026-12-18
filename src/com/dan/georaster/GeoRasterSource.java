package com.dan.georaster;

import java.io.ByteArrayOutputStream;
import java.io.Closeable;
import java.io.IOException;
import java.sql.Clob;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.DataFormatException;
import java.util.zip.Inflater;

import com.dan.crs.Crs;
import com.dan.geotiff.CellType;
import com.dan.geotiff.GdalMetadata;
import com.dan.geotiff.GeoReference;
import com.dan.geotiff.GeoTiffException;
import com.dan.geotiff.GeoTiffFile;
import com.dan.geotiff.RasterSource;

/**
 * Ein GeoRaster in Oracle als Quelle für Zellen, wie eine GeoTIFF-Datei: gelesen wird blockweise, nur was gebraucht wird,
 * und die Pyramide der Datenbank dient als Übersichten.
 * <p>
 * Die Blöcke liegen big-endian in der Rasterdatentabelle, BSQ, BIL oder BIP verschachtelt, ungepackt oder mit DEFLATE.
 * Randblöcke sind aufgefüllt. Auf kleinen Pyramidenstufen schrumpft ein Block auf die Größe der Stufe; welche Größe gilt,
 * zeigt die Länge des ersten Blocks der Stufe.
 */
public final class GeoRasterSource implements RasterSource {

    /** Woher die gespeicherten Bytes der Blöcke kommen: aus der Rasterdatentabelle oder, zum Prüfen, aus dem Speicher. */
    public interface Blocks extends Closeable {

        /** Die Bytes eines Blocks, wie sie gespeichert sind (vielleicht gepackt), oder {@code null}, wenn es ihn nicht gibt. */
        byte[] fetch(int level, int bandBlock, int rowBlock, int colBlock) throws IOException;

        /** Mehrere Blöcke einer Blockzeile auf einmal, von {@code first} bis {@code last}; fehlende sind {@code null}. */
        default byte[][] fetchRow(int level, int bandBlock, int rowBlock, int first, int last) throws IOException {
            byte[][] out = new byte[last - first + 1][];
            for (int c = first; c <= last; c++) {
                out[c - first] = fetch(level, bandBlock, rowBlock, c);
            }
            return out;
        }
    }

    /** Wie groß die Blöcke einer Stufe wirklich sind. */
    private record Shape(int rows, int cols, int rowBlocks, int colBlocks) { }

    /** So viel entpackte Blöcke bleiben höchstens im Speicher. */
    private static final long CACHE_BYTES = 96L << 20;

    private final String name;
    private final GeoRasterInfo info;
    private final Blocks blocks;
    private final GeoReference geo;
    private final GdalMetadata metadata;
    private final Double noData;
    private final boolean mask;
    private final double[][][] none;
    /** Dieselben Grenzen, so erweitert, wie die Zellen sie treffen: in der Genauigkeit der Zelltiefe. */
    private final double[][][] hit;
    private final Shape[] shapes;
    private final Map<Long, byte[]> cache = new LinkedHashMap<>(64, 0.75f, true);
    private long cached;

    /**
     * @param name  Anzeigename
     * @param crs   Koordinatensystem zur SRID oder {@code null}
     * @param units Einheit je Band oder {@code null}
     */
    public GeoRasterSource(String name, GeoRasterInfo info, Crs crs, String[] units, Blocks blocks) throws GeoTiffException {
        String packed = info.getCompression();
        if (!packed.equals("NONE") && !packed.equals("DEFLATE")) {
            throw new GeoTiffException("„" + name + "“ ist mit " + packed + " gepackt; gelesen werden GeoRaster ungepackt oder mit DEFLATE");
        }
        this.name = name;
        this.info = info;
        this.blocks = blocks;
        int n = info.getBands();
        geo = GeoReference.of(info.getTransform(), info.getTransform() == null ? null : crs, info.getSrid());
        String[] descriptions = new String[n];
        String[] colours = new String[n];
        String[] unit = new String[n];
        double[] scales = new double[n];
        double[] offsets = new double[n];
        int[] rgb = info.getDefaultRgb();
        none = new double[n][][];
        for (int b = 0; b < n; b++) {
            GeoRasterInfo.Layer l = info.getLayer(b + 1);
            descriptions[b] = l == null ? "" : l.id();
            colours[b] = "";
            if (rgb != null && n >= 3) {
                colours[b] = b == rgb[0] - 1 ? "Red" : b == rgb[1] - 1 ? "Green" : b == rgb[2] - 1 ? "Blue" : "";
            }
            unit[b] = units != null && b < units.length && units[b] != null ? units[b] : "";
            scales[b] = 1;
            double[] f = l != null && l.scaling() != null ? l.scaling() : info.getLayer(0) != null ? info.getLayer(0).scaling() : null;
            if (f != null && f[3] == 0 && f[2] != 0) {
                scales[b] = f[1] / f[2];
                offsets[b] = f[0] / f[2];
            }
            none[b] = info.noDataFor(b).toArray(new double[0][]);
        }
        metadata = GdalMetadata.of(descriptions, colours, unit, scales, offsets);
        noData = single();
        boolean anyNone = false;
        for (double[][] r : none) {
            anyNone |= r.length > 0;
        }
        mask = anyNone && noData == null;
        hit = new double[n][][];
        for (int b = 0; b < n; b++) {
            hit[b] = new double[none[b].length][];
            for (int i = 0; i < none[b].length; i++) {
                double lo = none[b][i][0];
                double hi = none[b][i][1];
                if (info.getDepth() == GeoRasterInfo.Depth.F32) {
                    lo = (float) lo;
                    hi = (float) hi;
                } else if (info.getDepth() == GeoRasterInfo.Depth.F64) {
                    lo -= cut(lo);
                    hi += cut(hi);
                }
                hit[b][i] = new double[] {lo, hi};
            }
        }
        shapes = new Shape[info.getPyramidLevels() + 1];
    }

    /**
     * Wie weit eine Zahl aus den Metadaten vom Wert in den Zellen entfernt sein kann. Manche Schreiber, etwa GDAL, nennen
     * NoData mit 15 Stellen, die Zellen tragen aber alle 17. Passt die Zahl in 15 Stellen, kann sie so gekürzt sein, und
     * es gilt eine halbe Einheit der 15. Stelle; sonst ist sie vollständig und gilt genau.
     */
    private static double cut(double v) {
        if (v == 0 || Double.isInfinite(v) || Double.isNaN(v)) {
            return 0;
        }
        java.math.BigDecimal exact = java.math.BigDecimal.valueOf(v);
        java.math.BigDecimal r = exact.round(new java.math.MathContext(15));
        if (r.compareTo(exact) != 0) {
            return 0;
        }
        int exponent = r.precision() - r.scale() - 1;
        return 0.5 * Math.pow(10, exponent - 14);
    }

    /** Ein einziger Wert für alle Bänder, oder {@code null}. */
    private Double single() {
        Double v = null;
        for (double[][] r : none) {
            if (r.length != 1 || r[0][0] != r[0][1] || v != null && v != r[0][0]) {
                return null;
            }
            v = r[0][0];
        }
        return v;
    }

    private Shape shape(int level, int rows, int cols) {
        int lh = info.rowsAt(level);
        int lw = info.columnsAt(level);
        return new Shape(rows, cols, (lh + rows - 1) / rows, (lw + cols - 1) / cols);
    }

    // ------------------------------------------------------------------ Öffnen aus Oracle

    /**
     * Öffnet ein GeoRaster. Die Verbindung gehört danach der Quelle und wird mit ihr geschlossen.
     *
     * @throws GeoTiffException wenn es das Raster nicht gibt oder es sich nicht lesen lässt
     */
    public static GeoRasterSource open(Connection con, GeoRasterKey key) throws IOException {
        try {
            GeoRasterKey k = key.isLegacy() ? resolve(con, key) : key;
            String col = GeoRasterKey.quote(k.column());
            String xml = null;
            try (PreparedStatement ps = con.prepareStatement("SELECT XMLSERIALIZE(DOCUMENT t." + col + ".metadata AS CLOB) FROM " + k.qualifiedTable()
                    + " t WHERE t." + col + ".rasterDataTable = ? AND t." + col + ".rasterID = ?")) {
                ps.setString(1, k.rdt());
                ps.setLong(2, k.rasterId());
                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next()) {
                        xml = text(rs.getClob(1));
                    }
                }
            }
            if (xml == null) {
                throw new GeoTiffException("Das GeoRaster " + k.title() + " gibt es in " + k.table() + " nicht (mehr)");
            }
            GeoRasterInfo info = GeoRasterInfo.parse(xml);
            String[] extra = extras(con, k);
            String shown = !extra[0].isEmpty() ? extra[0] : k.title();
            String[] units = extra[1].isEmpty() ? null : extra[1].split("\\|", -1);
            Crs crs = info.isReferenced() ? Srid.crs(con, info.getSrid()) : null;
            return new GeoRasterSource(shown, info, crs, units, new TableBlocks(con, k));
        } catch (SQLException ex) {
            closeQuietly(con);
            throw new GeoTiffException("Das GeoRaster ließ sich nicht lesen: " + ex.getMessage().strip(), ex);
        } catch (IOException | RuntimeException | Error ex) {
            closeQuietly(con);
            throw ex;
        }
    }

    /** Eine alte Nummer: die RID in {@code GR_SIMPLE}. */
    private static GeoRasterKey resolve(Connection con, GeoRasterKey key) throws SQLException, GeoTiffException {
        try (PreparedStatement ps = con.prepareStatement("SELECT t.\"RASTER\".rasterDataTable, t.\"RASTER\".rasterID FROM \"GR_SIMPLE\" t WHERE t.\"RID\" = ?")) {
            ps.setLong(1, key.rasterId());
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next() || rs.getString(1) == null) {
                    throw new GeoTiffException("In GR_SIMPLE gibt es die Nummer " + key.rasterId() + " nicht (mehr)");
                }
                return new GeoRasterKey(key.profile(), key.owner(), "GR_SIMPLE", "RASTER", rs.getString(1), rs.getLong(2), "GR_SIMPLE " + key.rasterId());
            }
        }
    }

    /** Name und Einheiten aus einer Tabelle, wie das Programm sie anlegt; sonst leer. */
    private static String[] extras(Connection con, GeoRasterKey k) throws SQLException {
        String[] out = {"", ""};
        List<String> found = new ArrayList<>();
        try (PreparedStatement ps = con.prepareStatement("SELECT column_name FROM all_tab_columns WHERE owner = NVL(?, USER) AND table_name = ?"
                + " AND column_name IN ('NAME', 'EINHEITEN')")) {
            ps.setString(1, k.owner().isEmpty() ? null : k.owner());
            ps.setString(2, k.table());
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    found.add(rs.getString(1));
                }
            }
        }
        if (found.size() < 2) {
            return out;
        }
        String col = GeoRasterKey.quote(k.column());
        try (PreparedStatement ps = con.prepareStatement("SELECT t.\"NAME\", t.\"EINHEITEN\" FROM " + k.qualifiedTable() + " t WHERE t." + col
                + ".rasterDataTable = ? AND t." + col + ".rasterID = ?")) {
            ps.setString(1, k.rdt());
            ps.setLong(2, k.rasterId());
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    out[0] = rs.getString(1) == null ? "" : rs.getString(1);
                    out[1] = rs.getString(2) == null ? "" : rs.getString(2);
                }
            }
        }
        return out;
    }

    static String text(Clob c) throws SQLException {
        if (c == null) {
            return null;
        }
        try {
            return c.getSubString(1, (int) c.length());
        } finally {
            c.free();
        }
    }

    private static void closeQuietly(Connection con) {
        try {
            con.close();
        } catch (SQLException ex) {
            // Die Verbindung ist ohnehin verloren
        }
    }

    /** Liest die Blöcke aus der Rasterdatentabelle. */
    private static final class TableBlocks implements Blocks {
        private final Connection con;
        private final PreparedStatement one;
        private final PreparedStatement row;
        private final long id;

        TableBlocks(Connection con, GeoRasterKey k) throws SQLException {
            this.con = con;
            this.id = k.rasterId();
            String rdt = k.qualifiedRdt();
            one = con.prepareStatement("SELECT rasterBlock FROM " + rdt + " WHERE rasterID = ? AND pyramidLevel = ? AND bandBlockNumber = ?"
                    + " AND rowBlockNumber = ? AND columnBlockNumber = ?");
            row = con.prepareStatement("SELECT columnBlockNumber, rasterBlock FROM " + rdt + " WHERE rasterID = ? AND pyramidLevel = ?"
                    + " AND bandBlockNumber = ? AND rowBlockNumber = ? AND columnBlockNumber BETWEEN ? AND ? ORDER BY columnBlockNumber");
        }

        @Override
        public synchronized byte[] fetch(int level, int bandBlock, int rowBlock, int colBlock) throws IOException {
            try {
                one.setLong(1, id);
                one.setInt(2, level);
                one.setInt(3, bandBlock);
                one.setInt(4, rowBlock);
                one.setInt(5, colBlock);
                try (ResultSet rs = one.executeQuery()) {
                    return rs.next() ? rs.getBytes(1) : null;
                }
            } catch (SQLException ex) {
                throw new GeoTiffException("Ein Block des GeoRasters ließ sich nicht lesen: " + ex.getMessage().strip(), ex);
            }
        }

        @Override
        public synchronized byte[][] fetchRow(int level, int bandBlock, int rowBlock, int first, int last) throws IOException {
            byte[][] out = new byte[last - first + 1][];
            try {
                row.setLong(1, id);
                row.setInt(2, level);
                row.setInt(3, bandBlock);
                row.setInt(4, rowBlock);
                row.setInt(5, first);
                row.setInt(6, last);
                try (ResultSet rs = row.executeQuery()) {
                    while (rs.next()) {
                        out[rs.getInt(1) - first] = rs.getBytes(2);
                    }
                }
                return out;
            } catch (SQLException ex) {
                throw new GeoTiffException("Blöcke des GeoRasters ließen sich nicht lesen: " + ex.getMessage().strip(), ex);
            }
        }

        @Override
        public synchronized void close() throws IOException {
            try {
                one.close();
                row.close();
                con.close();
            } catch (SQLException ex) {
                throw new IOException(ex.getMessage(), ex);
            }
        }
    }

    // ------------------------------------------------------------------ Angaben

    @Override
    public String getName() { return name; }

    public GeoRasterInfo getInfo() { return info; }

    @Override
    public int getWidth() { return info.getColumns(); }

    @Override
    public int getHeight() { return info.getRows(); }

    @Override
    public int getBandCount() { return info.getBands(); }

    @Override
    public CellType getCellType() { return info.getDepth().cellType(); }

    @Override
    public GeoReference getGeoReference() { return geo; }

    @Override
    public GdalMetadata getMetadata() { return metadata; }

    @Override
    public Double getNoData() { return noData; }

    @Override
    public boolean hasMask() { return mask; }

    @Override
    public int getLevelCount() { return info.getPyramidLevels() + 1; }

    @Override
    public int getWidth(int level) { return info.columnsAt(level); }

    @Override
    public int getHeight(int level) { return info.rowsAt(level); }

    @Override
    public int[] getBlockSize(int level) {
        Shape s;
        synchronized (this) {
            s = shapes[level];
        }
        if (s == null) {
            // Noch nicht nachgesehen: wie Oracle es hält, wird ein Block, der beide Seiten mehr als halb überragt, kleiner
            int lh = info.rowsAt(level);
            int lw = info.columnsAt(level);
            boolean small = lh <= info.getRowBlock() / 2 && lw <= info.getColumnBlock() / 2;
            return small ? new int[] {lw, lh} : new int[] {info.getColumnBlock(), info.getRowBlock()};
        }
        return new int[] {s.cols, s.rows};
    }

    @Override
    public boolean isBuiltIn() { return true; }

    @Override
    public int[] getColorTable() { return info.getBands() == 1 && info.getDepth().cellType().isInteger() ? info.colourTable() : null; }

    @Override
    public boolean isColourImage() {
        int[] rgb = info.getDefaultRgb();
        boolean bytes = info.getDepth() == GeoRasterInfo.Depth.U8;
        return info.getBands() >= 3 && bytes && (rgb == null || Arrays.equals(rgb, new int[] {1, 2, 3}));
    }

    @Override
    public boolean isWhiteZero() { return false; }

    @Override
    public String getBandMeaning(int band) {
        if (band == 0 && getColorTable() != null) {
            return "Farbtabelle";
        }
        if (isColourImage() && band < 3) {
            return new String[] {"Rot", "Grün", "Blau"}[band];
        }
        return "";
    }

    @Override
    public int rowsPerPass(int level) {
        int lw = info.columnsAt(level);
        int lh = info.rowsAt(level);
        int block = getBlockSize(level)[1];
        int few = Math.max(1, (4 << 20) / lw);
        return Math.max(1, Math.min(lh, (few + block - 1) / block * block));
    }

    // ------------------------------------------------------------------ Zellen

    /** Die wirkliche Blockgröße einer Stufe, nach der Länge ihres ersten Blocks. */
    private Shape shapeOf(int level) throws IOException {
        synchronized (this) {
            if (shapes[level] != null) {
                return shapes[level];
            }
        }
        int lh = info.rowsAt(level);
        int lw = info.columnsAt(level);
        int br = info.getRowBlock();
        int bc = info.getColumnBlock();
        byte[] first = unpack(blocks.fetch(level, 0, 0, 0), -1);
        Shape found = null;
        if (first == null) {
            found = shape(level, br, bc);
        } else {
            int[][] tries = {{br, bc}, {Math.min(br, lh), bc}, {br, Math.min(bc, lw)}, {Math.min(br, lh), Math.min(bc, lw)}};
            for (int[] t : tries) {
                if (first.length == bytes(t[0], t[1])) {
                    found = shape(level, t[0], t[1]);
                    break;
                }
            }
            if (found == null) {
                throw new GeoTiffException("Ein Block der Pyramidenstufe " + level + " hat eine unerwartete Größe (" + first.length + " Bytes)");
            }
        }
        synchronized (this) {
            shapes[level] = found;
        }
        return found;
    }

    /** Bytes eines entpackten Blocks dieser Größe. */
    private long bytes(int rows, int cols) {
        long cells = (long) rows * cols * info.getBandBlock();
        return (cells * info.getDepth().bits() + 7) / 8;
    }

    private byte[] unpack(byte[] stored, long expected) throws GeoTiffException {
        if (stored == null || !info.getCompression().equals("DEFLATE")) {
            return stored;
        }
        // Erst mit zlib-Kopf, wie GDAL und Oracle schreiben; sonst als rohe DEFLATE-Daten
        for (boolean raw : new boolean[] {false, true}) {
            Inflater inf = new Inflater(raw);
            try {
                inf.setInput(stored);
                ByteArrayOutputStream out = new ByteArrayOutputStream(expected > 0 ? (int) expected : stored.length * 4);
                byte[] buf = new byte[1 << 16];
                while (!inf.finished()) {
                    int n = inf.inflate(buf);
                    if (n == 0 && (inf.needsInput() || inf.needsDictionary())) {
                        break;
                    }
                    out.write(buf, 0, n);
                }
                if (inf.finished()) {
                    return out.toByteArray();
                }
            } catch (DataFormatException ex) {
                // nächster Versuch
            } finally {
                inf.end();
            }
        }
        throw new GeoTiffException("Ein DEFLATE-Block des GeoRasters ließ sich nicht entpacken");
    }

    /** Die entpackten Bytes eines Blocks, aus dem Speicher oder geholt; {@code null}, wenn es ihn nicht gibt. */
    private byte[] block(int level, int bandBlock, int rb, int cb, Shape s) throws IOException {
        long key = key(level, bandBlock, rb, cb);
        synchronized (cache) {
            byte[] b = cache.get(key);
            if (b != null) {
                return b;
            }
        }
        return keep(key, unpack(blocks.fetch(level, bandBlock, rb, cb), bytes(s.rows, s.cols)), s);
    }

    /** Holt eine Blockzeile auf einmal, soweit sie nicht schon im Speicher ist. */
    private void prefetch(int level, int bandBlock, int rb, int cb0, int cb1, Shape s) throws IOException {
        int first = cb0;
        synchronized (cache) {
            while (first <= cb1 && cache.containsKey(key(level, bandBlock, rb, first))) {
                first++;
            }
        }
        if (first >= cb1) {
            return; // ein einzelner fehlender Block wird beim Lesen geholt
        }
        byte[][] got = blocks.fetchRow(level, bandBlock, rb, first, cb1);
        for (int i = 0; i < got.length; i++) {
            if (got[i] != null) {
                keep(key(level, bandBlock, rb, first + i), unpack(got[i], bytes(s.rows, s.cols)), s);
            }
        }
    }

    private byte[] keep(long key, byte[] b, Shape s) throws GeoTiffException {
        if (b == null) {
            return null;
        }
        if (b.length < bytes(s.rows, s.cols)) {
            throw new GeoTiffException("Ein Block des GeoRasters ist kürzer als erwartet (" + b.length + " statt " + bytes(s.rows, s.cols) + " Bytes)");
        }
        synchronized (cache) {
            if (cache.put(key, b) == null) {
                cached += b.length;
            }
            var it = cache.entrySet().iterator();
            while (cached > CACHE_BYTES && it.hasNext()) {
                var e = it.next();
                if (e.getKey() != key) {
                    cached -= e.getValue().length;
                    it.remove();
                }
            }
        }
        return b;
    }

    private static long key(int level, int bandBlock, int rb, int cb) {
        return (long) level << 56 | (long) (bandBlock & 0xFFFF) << 40 | (long) (rb & 0xFFFFF) << 20 | cb & 0xFFFFF;
    }

    /** Stelle eines Werts im Block, gezählt in Zellen. */
    private long index(Shape s, int band, int r, int c) {
        int k = band % info.getBandBlock();
        int bb = info.getBandBlock();
        return switch (info.getInterleaving()) {
            case BSQ -> ((long) k * s.rows + r) * s.cols + c;
            case BIL -> ((long) r * bb + k) * s.cols + c;
            case BIP -> ((long) r * s.cols + c) * bb + k;
        };
    }

    /** Ein Wert aus den Bytes eines Blocks, big-endian. */
    private double value(byte[] b, long i) {
        GeoRasterInfo.Depth d = info.getDepth();
        int o;
        switch (d) {
            case BIT1, BIT2, BIT4 -> {
                long bit = i * d.bits();
                int v = (b[(int) (bit >>> 3)] & 0xFF) >>> (8 - d.bits() - (int) (bit & 7));
                return v & ((1 << d.bits()) - 1);
            }
            case U8 -> {
                return b[(int) i] & 0xFF;
            }
            case S8 -> {
                return b[(int) i];
            }
            case U16 -> {
                o = (int) (i * 2);
                return (b[o] & 0xFF) << 8 | b[o + 1] & 0xFF;
            }
            case S16 -> {
                o = (int) (i * 2);
                return (short) ((b[o] & 0xFF) << 8 | b[o + 1] & 0xFF);
            }
            case U32 -> {
                return int32(b, (int) (i * 4)) & 0xFFFFFFFFL;
            }
            case S32 -> {
                return int32(b, (int) (i * 4));
            }
            case F32 -> {
                return Float.intBitsToFloat(int32(b, (int) (i * 4)));
            }
            default -> {
                o = (int) (i * 8);
                return Double.longBitsToDouble((long) int32(b, o) << 32 | int32(b, o + 4) & 0xFFFFFFFFL);
            }
        }
    }

    private static int int32(byte[] b, int o) {
        return (b[o] & 0xFF) << 24 | (b[o + 1] & 0xFF) << 16 | (b[o + 2] & 0xFF) << 8 | b[o + 3] & 0xFF;
    }

    /** {@code NaN} für Werte ohne Daten. */
    private double checked(int band, double v) {
        for (double[] x : hit[band]) {
            if (v >= x[0] && v <= x[1]) {
                return Double.NaN;
            }
        }
        return v;
    }

    private void check(int level, int band, int x, int y, int w, int h) {
        if (band < 0 || band >= info.getBands() || level < 0 || level >= getLevelCount()) {
            throw new IllegalArgumentException("Band " + band + " oder Stufe " + level + " gibt es nicht");
        }
        if (x < 0 || y < 0 || w < 0 || h < 0 || x + w > info.columnsAt(level) || y + h > info.rowsAt(level)) {
            throw new IllegalArgumentException("Ausschnitt außerhalb des Rasters: " + x + ", " + y + ", " + w + " × " + h);
        }
    }

    @Override
    public void read(int level, int band, int x, int y, int w, int h, double[] out) throws IOException {
        scan(level, band, x, y, w, h, (cx, cy, v, n) -> System.arraycopy(v, 0, out, cy * w + cx, n));
    }

    @Override
    public void read(int level, int band, int x, int y, int w, int h, float[] out) throws IOException {
        scan(level, band, x, y, w, h, (cx, cy, v, n) -> {
            int o = cy * w + cx;
            for (int i = 0; i < n; i++) {
                out[o + i] = (float) v[i];
            }
        });
    }

    @Override
    public void scan(int level, int band, int x, int y, int w, int h, GeoTiffFile.CellRow sink) throws IOException {
        check(level, band, x, y, w, h);
        if (w == 0 || h == 0) {
            return;
        }
        Shape s = shapeOf(level);
        int bandBlock = band / info.getBandBlock();
        int cb0 = x / s.cols;
        int cb1 = (x + w - 1) / s.cols;
        double[] row = new double[w];
        for (int rb = y / s.rows; rb <= (y + h - 1) / s.rows; rb++) {
            prefetch(level, bandBlock, rb, cb0, cb1, s);
            int r0 = Math.max(y, rb * s.rows);
            int r1 = Math.min(y + h, (rb + 1) * s.rows);
            byte[][] got = new byte[cb1 - cb0 + 1][];
            for (int cb = cb0; cb <= cb1; cb++) {
                got[cb - cb0] = block(level, bandBlock, rb, cb, s);
            }
            for (int r = r0; r < r1; r++) {
                for (int c = x; c < x + w; c++) {
                    byte[] b = got[c / s.cols - cb0];
                    row[c - x] = b == null ? Double.NaN : checked(band, value(b, index(s, band, r - rb * s.rows, c % s.cols)));
                }
                sink.accept(0, r - y, row, w);
            }
        }
    }

    @Override
    public void sample(int level, int band, int[] cols, int[] rows, float[] out) throws IOException {
        check(level, band, 0, 0, 0, 0);
        Shape s = shapeOf(level);
        int bandBlock = band / info.getBandBlock();
        int n = cols.length;
        for (int j = 0; j < rows.length; j++) {
            int rb = rows[j] / s.rows;
            for (int i = 0; i < n; i++) {
                byte[] b = block(level, bandBlock, rb, cols[i] / s.cols, s);
                out[j * n + i] = b == null ? Float.NaN : (float) checked(band, value(b, index(s, band, rows[j] - rb * s.rows, cols[i] % s.cols)));
            }
        }
    }

    @Override
    public long sampleCost(int level, int[] cols, int[] rows) {
        int[] size = getBlockSize(level);
        long blocksAcross = cols.length == 0 ? 0 : Arrays.stream(cols).map(c -> c / size[0]).distinct().count();
        long blocksDown = rows.length == 0 ? 0 : Arrays.stream(rows).map(r -> r / size[1]).distinct().count();
        return blocksAcross * blocksDown * size[0] * size[1];
    }

    @Override
    public void close() throws IOException {
        synchronized (cache) {
            cache.clear();
            cached = 0;
        }
        blocks.close();
    }
}
