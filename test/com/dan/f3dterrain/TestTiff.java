package com.dan.f3dterrain;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.List;
import java.util.TreeMap;
import java.util.stream.IntStream;
import java.util.zip.Deflater;

/**
 * Schreibt GeoTIFFs für die Prüfläufe: beliebig groß, in Kacheln oder
 * Streifen, mit oder ohne Kompression und Übersichten. Die Werte kommen aus
 * einer Formel, deshalb lässt sich jede gelesene Zelle nachrechnen.
 */
public final class TestTiff {

    /** Wert der Zelle, so wie er in der Datei steht; gezählt von links oben. */
    public interface Cells {
        double at(int x, int y);
    }

    private final int width;
    private final int height;
    private final Cells cells;

    boolean floats = true;
    /** Kantenlänge der Kacheln oder 0 für Streifen. */
    int tile = 256;
    int stripRows = 16;
    boolean deflate = true;
    /** Übersichten durch fortgesetztes Halbieren, jeweils Mittelwerte, bis 256 Zellen. */
    boolean overviews;
    /** {@code null} = kein Vermerk in der Datei. */
    Double noData;
    double scale = 1;
    double offset;
    /** Zellgröße nach Osten und Norden, in der Einheit des Koordinatensystems. */
    public double cellX = 1;
    public double cellY = 1;
    /** Nordwestecke. */
    public double west = 500_000;
    public double north = 6_000_000;
    /** 0 = keine Lage; sonst ETRS89 / UTM 32N, ein anderes System aus Metern oder 4326 für Länge und Breite. */
    public int epsg = 25832;
    boolean southUp;

    private FileChannel out;
    private long end;

    public TestTiff(int width, int height, Cells cells) {
        this.width = width;
        this.height = height;
        this.cells = cells;
    }

    public void write(Path file) throws IOException {
        try (FileChannel ch = FileChannel.open(file, StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING, StandardOpenOption.WRITE)) {
            out = ch;
            end = 8;
            List<TreeMap<Integer, byte[]>> dirs = new ArrayList<>();
            dirs.add(image(width, height, cells, false));
            if (overviews) {
                Cells from = cells;
                for (int w = width, h = height; Math.max(w, h) > 256;) {
                    int nw = (w + 1) / 2;
                    int nh = (h + 1) / 2;
                    from = half(from, w, h, nw, nh);
                    dirs.add(image(nw, nh, from, true));
                    w = nw;
                    h = nh;
                }
            }
            ByteBuffer head = buffer(8).put((byte) 'I').put((byte) 'I').putShort((short) 42);
            long at = end + (end & 1);
            head.putInt((int) at);
            ch.write(head.flip(), 0);
            for (int i = 0; i < dirs.size(); i++) {
                at = directory(dirs.get(i), at, i + 1 < dirs.size());
            }
        }
    }

    private Cells half(Cells from, int fw, int fh, int w, int h) {
        double[] v = new double[w * h];
        IntStream.range(0, h).parallel().forEach(y -> {
            for (int x = 0; x < w; x++) {
                double s = 0;
                int n = 0;
                for (int yy = 2 * y; yy < Math.min(fh, 2 * y + 2); yy++) {
                    for (int xx = 2 * x; xx < Math.min(fw, 2 * x + 2); xx++) {
                        double d = from.at(xx, yy);
                        if (noData == null || d != noData) {
                            s += d;
                            n++;
                        }
                    }
                }
                v[y * w + x] = n == 0 ? noData : s / n;
            }
        });
        return (x, y) -> x < w && y < h ? v[y * w + x] : noData == null ? 0 : noData;
    }

    // ------------------------------------------------------------------ Aufbau

    private static ByteBuffer buffer(int n) {
        return ByteBuffer.allocate(n).order(ByteOrder.LITTLE_ENDIAN);
    }

    private static byte[] shorts(int... v) {
        ByteBuffer b = buffer(2 * v.length);
        for (int i : v) {
            b.putShort((short) i);
        }
        return b.array();
    }

    private static byte[] ints(long... v) {
        ByteBuffer b = buffer(4 * v.length);
        for (long i : v) {
            b.putInt((int) i);
        }
        return b.array();
    }

    private static byte[] doubles(double... v) {
        ByteBuffer b = buffer(8 * v.length);
        for (double d : v) {
            b.putDouble(d);
        }
        return b.array();
    }

    private static byte[] text(String s) {
        return (s + "\0").getBytes(StandardCharsets.US_ASCII);
    }

    private TreeMap<Integer, byte[]> image(int w, int h, Cells from, boolean overview) throws IOException {
        int bw = tile > 0 ? tile : w;
        int bh = tile > 0 ? tile : stripRows;
        int across = (w + bw - 1) / bw;
        int down = (h + bh - 1) / bh;
        long[] offsets = new long[across * down];
        long[] counts = new long[across * down];
        int batch = Math.max(across, 64);
        for (int first = 0; first < offsets.length; first += batch) {
            int f = first;
            byte[][] data = new byte[Math.min(batch, offsets.length - first)][];
            IntStream.range(0, data.length).parallel().forEach(i -> data[i] = block(from, (f + i) % across * bw, (f + i) / across * bh, bw,
                    tile > 0 ? bh : Math.min(bh, h - (f + i) / across * bh), w, h));
            for (int i = 0; i < data.length; i++) {
                offsets[f + i] = end;
                counts[f + i] = data[i].length;
                out.write(ByteBuffer.wrap(data[i]), end);
                end += data[i].length;
            }
        }
        TreeMap<Integer, byte[]> t = new TreeMap<>();
        if (overview) {
            t.put(254, ints(1));
        }
        t.put(256, ints(w));
        t.put(257, ints(h));
        t.put(258, shorts(floats ? 32 : 16));
        t.put(259, shorts(deflate ? 8 : 1));
        t.put(262, shorts(1));
        t.put(277, shorts(1));
        t.put(339, shorts(floats ? 3 : 2));
        if (tile > 0) {
            t.put(322, ints(bw));
            t.put(323, ints(bh));
            t.put(324, ints(offsets));
            t.put(325, ints(counts));
        } else {
            t.put(273, ints(offsets));
            t.put(278, ints(bh));
            t.put(279, ints(counts));
        }
        if (noData != null) {
            t.put(42113, text(noData == Math.rint(noData) ? String.valueOf(noData.longValue()) : noData.toString()));
        }
        if (!overview && epsg != 0) {
            if (southUp) {
                t.put(34264, doubles(cellX, 0, 0, west, 0, cellY, 0, north, 0, 0, 0, 0, 0, 0, 0, 1));
            } else {
                t.put(33550, doubles(cellX, cellY, 0));
                t.put(33922, doubles(0, 0, 0, west, north, 0));
            }
            boolean degrees = epsg == 4326;
            t.put(34735, shorts(1, 1, 0, 3, 1024, 0, 1, degrees ? 2 : 1, 1025, 0, 1, 1, degrees ? 2048 : 3072, 0, 1, epsg));
            if (scale != 1 || offset != 0) {
                t.put(42112, text("<GDALMetadata><Item name=\"OFFSET\" sample=\"0\" role=\"offset\">" + offset
                        + "</Item><Item name=\"SCALE\" sample=\"0\" role=\"scale\">" + scale + "</Item></GDALMetadata>"));
            }
        }
        return t;
    }

    private byte[] block(Cells from, int bx, int by, int bw, int bh, int w, int h) {
        ByteBuffer b = buffer(bw * bh * (floats ? 4 : 2));
        for (int y = by; y < by + bh; y++) {
            for (int x = bx; x < bx + bw; x++) {
                double v = x < w && y < h ? from.at(x, y) : 0;
                if (floats) {
                    b.putFloat((float) v);
                } else {
                    b.putShort((short) Math.round(v));
                }
            }
        }
        if (!deflate) {
            return b.array();
        }
        Deflater d = new Deflater(1);
        try {
            d.setInput(b.array());
            d.finish();
            ByteArrayOutputStream packed = new ByteArrayOutputStream(b.capacity() / 2);
            byte[] part = new byte[1 << 15];
            while (!d.finished()) {
                packed.write(part, 0, d.deflate(part));
            }
            return packed.toByteArray();
        } finally {
            d.end();
        }
    }

    private static final java.util.Set<Integer> SHORT = java.util.Set.of(258, 259, 262, 277, 339, 34735);
    private static final java.util.Set<Integer> TEXT = java.util.Set.of(42112, 42113);
    private static final java.util.Set<Integer> DOUBLE = java.util.Set.of(33550, 33922, 34264);

    private long directory(TreeMap<Integer, byte[]> tags, long at, boolean more) throws IOException {
        int size = 2 + 12 * tags.size() + 4;
        long extra = at + size;
        ByteBuffer dir = buffer(size).putShort((short) tags.size());
        for (var e : tags.entrySet()) {
            byte[] v = e.getValue();
            int type = SHORT.contains(e.getKey()) ? 3 : TEXT.contains(e.getKey()) ? 2 : DOUBLE.contains(e.getKey()) ? 12 : 4;
            int unit = type == 3 ? 2 : type == 2 ? 1 : type == 12 ? 8 : 4;
            dir.putShort((short) (int) e.getKey()).putShort((short) type).putInt(v.length / unit);
            if (v.length <= 4) {
                dir.put(v).put(new byte[4 - v.length]);
            } else {
                dir.putInt((int) extra);
                out.write(ByteBuffer.wrap(v), extra);
                extra += v.length + (v.length & 1);
            }
        }
        dir.putInt(more ? (int) extra : 0);
        out.write(dir.flip(), at);
        return extra;
    }
}
