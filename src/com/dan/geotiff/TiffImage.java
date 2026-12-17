package com.dan.geotiff;

import java.io.IOException;
import java.lang.ref.SoftReference;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.stream.IntStream;

/**
 * Ein Bild der Datei (Hauptbild, Übersicht oder Maske): kennt seinen Aufbau
 * aus Streifen oder Kacheln und liefert rechteckige Ausschnitte eines Bandes.
 */
final class TiffImage {

    static final int T_SUBFILE = 254;
    private static final int T_WIDTH = 256;
    private static final int T_HEIGHT = 257;
    private static final int T_BITS = 258;
    private static final int T_COMPRESSION = 259;
    private static final int T_PHOTOMETRIC = 262;
    private static final int T_FILL_ORDER = 266;
    private static final int T_STRIP_OFFSETS = 273;
    private static final int T_SAMPLES = 277;
    private static final int T_ROWS_PER_STRIP = 278;
    private static final int T_STRIP_COUNTS = 279;
    private static final int T_PLANAR = 284;
    private static final int T_PREDICTOR = 317;
    private static final int T_COLORMAP = 320;
    private static final int T_TILE_WIDTH = 322;
    private static final int T_TILE_HEIGHT = 323;
    private static final int T_TILE_OFFSETS = 324;
    private static final int T_TILE_COUNTS = 325;
    private static final int T_EXTRA_SAMPLES = 338;
    private static final int T_SAMPLE_FORMAT = 339;
    private static final int T_JPEG_TABLES = 347;

    static final int PHOTO_WHITE_ZERO = 0;
    static final int PHOTO_RGB = 2;
    static final int PHOTO_PALETTE = 3;
    static final int PHOTO_YCBCR = 6;

    /** Unkomprimierte Streifen werden höchstens in Stücken dieser Größe geholt. */
    private static final int CHUNK = 1 << 20;
    private static final int LARGE_BLOCK = 4 << 20;

    private record Large(int index, ByteBuffer data) { }

    /** Der zuletzt entpackte sehr große Block. */
    private volatile SoftReference<Large> large = new SoftReference<>(null);

    /** Nimmt eine Zeile eines Ausschnitts entgegen; Aufrufe kommen aus mehreren Threads, aber nie zweimal für dieselbe Stelle. */
    interface RowSink {
        void put(int x, int y, double[] values, int count);
    }

    private final TiffSource src;
    final Ifd ifd;
    final int width;
    final int height;
    final int bands;
    final CellType type;
    final boolean tiled;
    final boolean separate;
    final int blockWidth;
    final int blockHeight;
    final int compression;
    final int predictor;
    final int photometric;
    final long[] extraSamples;
    private final int fillOrder;
    private final int across;
    private final int down;
    private final int perPixel;
    private final int rowBytes;
    private final long[] offsets;
    private final long[] counts;
    private final byte[] jpegTables;

    private TiffImage(TiffSource src, Ifd ifd) throws IOException {
        this.src = src;
        this.ifd = ifd;
        width = size(ifd.first(T_WIDTH, 0), "Breite");
        height = size(ifd.first(T_HEIGHT, 0), "Höhe");
        bands = (int) Math.max(1, ifd.first(T_SAMPLES, 1));
        type = CellType.of(same(ifd.longs(T_BITS), 1, "Bits je Wert"), same(ifd.longs(T_SAMPLE_FORMAT), 1, "Zahlentypen"));
        compression = (int) ifd.first(T_COMPRESSION, Codecs.NONE);
        predictor = (int) ifd.first(T_PREDICTOR, 1);
        photometric = (int) ifd.first(T_PHOTOMETRIC, -1);
        fillOrder = (int) ifd.first(T_FILL_ORDER, 1);
        separate = ifd.first(T_PLANAR, 1) == 2 && bands > 1;
        extraSamples = ifd.longs(T_EXTRA_SAMPLES);
        jpegTables = ifd.bytes(T_JPEG_TABLES);
        tiled = ifd.has(T_TILE_WIDTH);
        if (tiled) {
            blockWidth = size(ifd.first(T_TILE_WIDTH, 0), "Kachelbreite");
            blockHeight = size(ifd.first(T_TILE_HEIGHT, 0), "Kachelhöhe");
        } else {
            blockWidth = width;
            blockHeight = (int) Math.max(1, Math.min(height, ifd.first(T_ROWS_PER_STRIP, height)));
        }
        across = (int) (((long) width + blockWidth - 1) / blockWidth);
        down = (int) (((long) height + blockHeight - 1) / blockHeight);
        perPixel = separate ? 1 : bands;
        long rb = ((long) blockWidth * perPixel * type.bits() + 7) / 8;
        if (rb > Integer.MAX_VALUE - 16) {
            throw new GeoTiffException("Eine Zeile ist mit " + rb + " Byte zu groß");
        }
        rowBytes = (int) rb;
        long[] off = ifd.longs(tiled ? T_TILE_OFFSETS : T_STRIP_OFFSETS);
        if (off.length == 0) {
            off = ifd.longs(tiled ? T_STRIP_OFFSETS : T_TILE_OFFSETS); // manche Programme verwechseln die Felder
        }
        long[] cnt = ifd.longs(tiled ? T_TILE_COUNTS : T_STRIP_COUNTS);
        if (cnt.length == 0) {
            cnt = ifd.longs(tiled ? T_STRIP_COUNTS : T_TILE_COUNTS);
        }
        long blocks = (long) across * down * (separate ? bands : 1);
        if (off.length < blocks) {
            throw new GeoTiffException("Die Datei ist beschädigt: " + off.length + " statt " + blocks + " Datenblöcke verzeichnet");
        }
        if (cnt.length < blocks) {
            if (compression != Codecs.NONE) {
                throw new GeoTiffException("Die Datei ist beschädigt: Die Längen der Datenblöcke fehlen");
            }
            cnt = new long[off.length]; // unkomprimiert ergibt sich die Länge aus dem Aufbau
            for (int i = 0; i < cnt.length; i++) {
                cnt[i] = off[i] == 0 ? 0 : (long) rowBytes * rowsIn(i);
            }
        }
        offsets = off;
        counts = cnt;
    }

    static TiffImage of(TiffSource src, Ifd ifd) throws IOException {
        return new TiffImage(src, ifd);
    }

    private static int size(long v, String what) throws GeoTiffException {
        if (v <= 0 || v > Integer.MAX_VALUE - 16) {
            throw new GeoTiffException("Die Datei ist beschädigt: " + what + " " + v);
        }
        return (int) v;
    }

    private static int same(long[] v, int fallback, String what) throws GeoTiffException {
        for (long x : v) {
            if (x != v[0]) {
                throw GeoTiffException.unsupported("Bänder mit unterschiedlichen Angaben für " + what + " werden nicht unterstützt");
            }
        }
        return v.length == 0 ? fallback : (int) Math.min(v[0], 1 << 20);
    }

    /** Farbtabelle als 0xRRGGBB je Wert oder {@code null}. */
    int[] colorTable() throws IOException {
        if (photometric != PHOTO_PALETTE) {
            return null;
        }
        long[] map = ifd.longs(T_COLORMAP);
        int n = map.length / 3;
        if (n == 0) {
            return null;
        }
        int[] out = new int[n];
        for (int i = 0; i < n; i++) {
            out[i] = (int) (map[i] >> 8) << 16 | (int) (map[n + i] >> 8) << 8 | (int) (map[2 * n + i] >> 8);
        }
        return out;
    }

    /** Größe aller Datenblöcke in der Datei. */
    long storedBytes() {
        long sum = 0;
        for (long c : counts) {
            sum += c;
        }
        return sum;
    }

    /** Zeilen, die in Block {@code index} gespeichert sind; der letzte Streifen darf kürzer sein, Kacheln sind immer voll. */
    private int rowsIn(int index) {
        if (tiled) {
            return blockHeight;
        }
        int row = index / across % down;
        return Math.min(blockHeight, height - row * blockHeight);
    }

    /**
     * Liest einen Ausschnitt eines Bandes, verteilt auf alle Kerne.
     *
     * @param fill Wert für Blöcke, die in der Datei ausgelassen sind
     */
    void read(int band, int x, int y, int w, int h, double fill, RowSink sink) throws IOException {
        if (!Codecs.isBuiltIn(compression)) {
            throw GeoTiffException.unsupported("Die Kompression " + Codecs.name(compression) + " ist nicht eingebaut");
        }
        int c0 = x / blockWidth;
        int c1 = (x + w - 1) / blockWidth;
        int r0 = y / blockHeight;
        int r1 = (y + h - 1) / blockHeight;
        int nc = c1 - c0 + 1;
        int total = Math.multiplyExact(nc, r1 - r0 + 1);
        boolean keep = perPixel > 1 && (long) total * blockHeight * rowBytes <= BlockCache.LIMIT / 2;
        try {
            IntStream range = IntStream.range(0, total);
            (total > 1 ? range.parallel() : range).forEach(i -> {
                try {
                    block(band, c0 + i % nc, r0 + i / nc, x, y, w, h, fill, keep, sink);
                } catch (IOException ex) {
                    throw new Wrapped(ex);
                }
            });
        } catch (Wrapped ex) {
            throw ex.unwrap();
        }
    }

    /** Nimmt die Werte einer Stichprobenzeile entgegen: {@code out[i]} gehört zur Spalte {@code cols[first + i]}. */
    interface SampleSink {
        void put(int first, int rowIndex, double[] out, int count);
    }

    /**
     * Liest einzelne Zellen: alle Kreuzungen der angegebenen Spalten und Zeilen (beide aufsteigend). Entpackt werden nur
     * Blöcke, in denen eine davon liegt.
     */
    void sample(int band, int[] cols, int[] rows, double fill, SampleSink sink) throws IOException {
        if (!Codecs.isBuiltIn(compression)) {
            throw GeoTiffException.unsupported("Die Kompression " + Codecs.name(compression) + " ist nicht eingebaut");
        }
        int[] colRuns = runs(cols, blockWidth);
        int[] rowRuns = runs(rows, blockHeight);
        int nc = colRuns.length - 1;
        int total = Math.multiplyExact(nc, rowRuns.length - 1);
        try {
            IntStream.range(0, total).parallel().forEach(i -> {
                try {
                    sampleBlock(band, cols, colRuns[i % nc], colRuns[i % nc + 1], rows, rowRuns[i / nc], rowRuns[i / nc + 1], fill, sink);
                } catch (IOException ex) {
                    throw new Wrapped(ex);
                }
            });
        } catch (Wrapped ex) {
            throw ex.unwrap();
        }
    }

    /** Anfänge der Abschnitte, die im selben Block liegen, dazu am Ende die Länge. */
    private static int[] runs(int[] at, int block) {
        int[] out = new int[at.length + 1];
        int n = 0;
        for (int i = 0; i < at.length; i++) {
            if (i == 0 || at[i] / block != at[i - 1] / block) {
                out[n++] = i;
            }
        }
        out[n++] = at.length;
        return java.util.Arrays.copyOf(out, n);
    }

    /** Zellen, die für eine Stichprobe zu entpacken wären. */
    long sampleCost(int[] cols, int[] rows) {
        long blocks = (long) (runs(cols, blockWidth).length - 1) * (runs(rows, blockHeight).length - 1);
        return plain() ? (long) (runs(cols, blockWidth).length - 1) * blockWidth * rows.length : blocks * blockWidth * blockHeight;
    }

    /** {@code true}: Zeilen lassen sich einzeln aus der Datei holen, ohne den ganzen Block zu entpacken. */
    private boolean plain() {
        return compression == Codecs.NONE && fillOrder != 2;
    }

    private void sampleBlock(int band, int[] cols, int c0, int c1, int[] rows, int r0, int r1, double fill, SampleSink sink) throws IOException {
        int col = cols[c0] / blockWidth;
        int row = rows[r0] / blockHeight;
        int index = row * across + col + (separate ? band * across * down : 0);
        int from = cols[c0] - col * blockWidth;
        int span = cols[c1 - 1] - cols[c0] + 1;
        double[] line = new double[span];
        double[] out = new double[c1 - c0];
        boolean missing = counts[index] == 0 || offsets[index] == 0;
        ByteBuffer b = missing || plain() ? null : decode(index, false);
        for (int r = r0; r < r1; r++) {
            int inBlock = rows[r] - row * blockHeight;
            if (missing) {
                java.util.Arrays.fill(line, fill);
            } else if (b != null) {
                row(b, inBlock, from, span, separate ? 0 : band, line);
            } else {
                row(src.read(offsets[index] + (long) inBlock * rowBytes, rowBytes), 0, from, span, separate ? 0 : band, line);
            }
            for (int c = c0; c < c1; c++) {
                out[c - c0] = line[cols[c] - cols[c0]];
            }
            sink.put(c0, r, out, c1 - c0);
        }
    }

    private static final class Wrapped extends RuntimeException {
        private static final long serialVersionUID = 1L;

        Wrapped(IOException cause) {
            super(cause);
        }

        IOException unwrap() {
            return (IOException) getCause();
        }
    }

    /** @param keep der Block wird gleich noch einmal für ein anderes Band gebraucht */
    private void block(int band, int col, int row, int x, int y, int w, int h, double fill, boolean keep, RowSink sink) throws IOException {
        int index = row * across + col + (separate ? band * across * down : 0);
        int bx = col * blockWidth;
        int by = row * blockHeight;
        int xa = Math.max(x, bx);
        int xe = (int) Math.min((long) x + w, (long) bx + blockWidth);
        int ya = Math.max(y, by);
        int ye = (int) Math.min((long) y + h, (long) by + rowsIn(index));
        int n = xe - xa;
        double[] values = new double[n];
        if (counts[index] == 0 || offsets[index] == 0) {
            java.util.Arrays.fill(values, fill);
            for (int yy = ya; yy < ye; yy++) {
                sink.put(xa - x, yy - y, values, n);
            }
            return;
        }
        int bandAt = separate ? 0 : band;
        if (compression == Codecs.NONE && fillOrder != 2) {
            int step = Math.max(1, CHUNK / rowBytes);
            for (int from = ya; from < ye; from += step) {
                int to = Math.min(ye, from + step);
                ByteBuffer b = src.read(offsets[index] + (long) (from - by) * rowBytes, (long) (to - from) * rowBytes);
                for (int yy = from; yy < to; yy++) {
                    row(b, yy - from, xa - bx, n, bandAt, values);
                    sink.put(xa - x, yy - y, values, n);
                }
            }
            return;
        }
        ByteBuffer b = decode(index, keep);
        for (int yy = ya; yy < ye; yy++) {
            row(b, yy - by, xa - bx, n, bandAt, values);
            sink.put(xa - x, yy - y, values, n);
        }
    }

    /**
     * Entpackt einen Block vollständig. Manche Programme schreiben das ganze Bild in einen einzigen Streifen; ein so
     * großer Block bleibt stehen, solange Speicher da ist, damit nicht jeder Ausschnitt ihn neu entpackt.
     */
    private ByteBuffer decode(int index, boolean keep) throws IOException {
        if ((long) rowBytes * rowsIn(index) < LARGE_BLOCK) {
            if (!keep) {
                return unpack(index);
            }
            ByteBuffer b = BlockCache.get(this, index);
            if (b == null) {
                b = unpack(index);
                BlockCache.put(this, index, b);
            }
            return b;
        }
        Large l = large.get();
        if (l == null || l.index != index) {
            l = new Large(index, unpack(index));
            large = new SoftReference<>(l);
        }
        return l.data;
    }

    private ByteBuffer unpack(int index) throws IOException {
        int rows = rowsIn(index);
        long size = (long) rowBytes * rows;
        if (size > Integer.MAX_VALUE - 16) {
            throw GeoTiffException.unsupported("Ein komprimierter Datenblock ist mit " + size + " Byte zu groß");
        }
        byte[] raw = src.read(offsets[index], counts[index]).array();
        if (compression == Codecs.JPEG) {
            if (type.bits() != 8 || type.kind() != CellType.Kind.UNSIGNED) {
                throw GeoTiffException.unsupported("JPEG mit " + type.bits() + " Bit je Wert ist nicht eingebaut");
            }
            return ByteBuffer.wrap(Codecs.jpeg(raw, jpegTables, blockWidth, rows, perPixel, photometric == PHOTO_YCBCR));
        }
        if (fillOrder == 2) {
            for (int i = 0; i < raw.length; i++) {
                raw[i] = (byte) (Integer.reverse(raw[i]) >>> 24);
            }
        }
        byte[] data = Codecs.decode(compression, raw, (int) size);
        ByteOrder order = src.order();
        if (compression != Codecs.PACKBITS && compression != Codecs.NONE) {
            if (predictor == 2) {
                Codecs.undoHorizontal(data, order, rows, rowBytes, perPixel, type.bits());
            } else if (predictor == 3) {
                if (type.kind() != CellType.Kind.FLOAT) {
                    throw new GeoTiffException("Die Datei ist beschädigt: Predictor 3 gilt nur für Kommazahlen");
                }
                Codecs.undoFloat(data, rows, rowBytes, perPixel, type.bits());
                order = ByteOrder.BIG_ENDIAN;
            } else if (predictor != 1) {
                throw GeoTiffException.unsupported("Unbekannter Predictor " + predictor);
            }
        }
        if (data.length < size) {
            throw new GeoTiffException("Ein Datenblock ist unvollständig: " + data.length + " statt " + size + " Byte");
        }
        return ByteBuffer.wrap(data).order(order);
    }

    /** Holt {@code n} Werte eines Bandes aus einer Zeile des entpackten Blocks. */
    private void row(ByteBuffer b, int row, int from, int n, int band, double[] out) {
        int bits = type.bits();
        int start = row * rowBytes;
        if ((bits & 7) != 0) {
            long bit = (long) start * 8 + ((long) from * perPixel + band) * bits;
            int step = perPixel * bits;
            for (int i = 0; i < n; i++, bit += step) {
                long v = 0;
                for (int k = 0; k < bits; k++) {
                    long at = bit + k;
                    v = v << 1 | b.get((int) (at >> 3)) >> 7 - (int) (at & 7) & 1;
                }
                out[i] = v;
            }
            return;
        }
        int size = bits / 8;
        int step = perPixel * size;
        int p = start + (from * perPixel + band) * size;
        switch (type.kind()) {
            case UNSIGNED -> {
                // 24 Bit stehen wie bei GDAL als gepackte Bits, also immer mit dem höchsten Byte zuerst
                switch (size) {
                    case 1 -> { for (int i = 0; i < n; i++, p += step) { out[i] = b.get(p) & 0xFF; } }
                    case 2 -> { for (int i = 0; i < n; i++, p += step) { out[i] = b.getShort(p) & 0xFFFF; } }
                    case 3 -> { for (int i = 0; i < n; i++, p += step) { out[i] = (b.get(p) & 0xFF) << 16 | (b.get(p + 1) & 0xFF) << 8 | b.get(p + 2) & 0xFF; } }
                    case 4 -> { for (int i = 0; i < n; i++, p += step) { out[i] = b.getInt(p) & 0xFFFFFFFFL; } }
                    default -> { for (int i = 0; i < n; i++, p += step) { out[i] = unsigned(b.getLong(p)); } }
                }
            }
            case SIGNED -> {
                switch (size) {
                    case 1 -> { for (int i = 0; i < n; i++, p += step) { out[i] = b.get(p); } }
                    case 2 -> { for (int i = 0; i < n; i++, p += step) { out[i] = b.getShort(p); } }
                    case 4 -> { for (int i = 0; i < n; i++, p += step) { out[i] = b.getInt(p); } }
                    default -> { for (int i = 0; i < n; i++, p += step) { out[i] = b.getLong(p); } }
                }
            }
            case FLOAT -> {
                switch (size) {
                    case 2 -> { for (int i = 0; i < n; i++, p += step) { out[i] = Float.float16ToFloat(b.getShort(p)); } }
                    case 3 -> { for (int i = 0; i < n; i++, p += step) { out[i] = float24(int24(b, p)); } }
                    case 4 -> { for (int i = 0; i < n; i++, p += step) { out[i] = b.getFloat(p); } }
                    default -> { for (int i = 0; i < n; i++, p += step) { out[i] = b.getDouble(p); } }
                }
            }
            case COMPLEX_INT -> {
                for (int i = 0; i < n; i++, p += step) {
                    out[i] = size == 4 ? b.getShort(p) : b.getInt(p);
                }
            }
            case COMPLEX_FLOAT -> {
                for (int i = 0; i < n; i++, p += step) {
                    out[i] = size == 4 ? Float.float16ToFloat(b.getShort(p)) : size == 8 ? b.getFloat(p) : b.getDouble(p);
                }
            }
        }
    }

    private static int int24(ByteBuffer b, int p) {
        int a = b.get(p) & 0xFF;
        int m = b.get(p + 1) & 0xFF;
        int c = b.get(p + 2) & 0xFF;
        return b.order() == ByteOrder.BIG_ENDIAN ? a << 16 | m << 8 | c : c << 16 | m << 8 | a;
    }

    private static double unsigned(long v) {
        return v >= 0 ? v : (v >>> 1 | v & 1) * 2.0;
    }

    /** Kommazahl mit 24 Bit: 1 Bit Vorzeichen, 7 Bit Exponent, 16 Bit Mantisse. */
    private static double float24(int v) {
        int sign = v >> 23 & 1;
        int exp = v >> 16 & 0x7F;
        int man = v & 0xFFFF;
        double m = exp == 0 ? Math.scalb(man / 65536.0, -62)
                : exp == 127 ? man == 0 ? Double.POSITIVE_INFINITY : Double.NaN : Math.scalb(1 + man / 65536.0, exp - 63);
        return sign == 0 ? m : -m;
    }
}
