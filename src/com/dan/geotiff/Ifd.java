package com.dan.geotiff;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.TreeMap;

/** Ein Verzeichnis (Image File Directory): die Felder eines Bildes, Werte erst bei Bedarf gelesen. */
final class Ifd {

    /** Bytes je Wert für die Feldtypen 1 bis 18 (14 und 15 gibt es nicht). */
    private static final int[] SIZE = {0, 1, 1, 2, 4, 8, 1, 1, 2, 4, 8, 4, 8, 4, 0, 0, 8, 8, 8};

    private record Field(int type, long count, long offset) { }

    private final TiffSource src;
    private final Map<Integer, Field> fields = new TreeMap<>();
    private long next;

    private Ifd(TiffSource src) {
        this.src = src;
    }

    static Ifd read(TiffSource src, long offset) throws IOException {
        Ifd ifd = new Ifd(src);
        boolean big = src.isBigTiff();
        int countSize = big ? 8 : 2;
        int entrySize = big ? 20 : 12;
        int pointerSize = big ? 8 : 4;
        ByteBuffer c = src.read(offset, countSize);
        long n = big ? c.getLong(0) : c.getShort(0) & 0xFFFF;
        if (n <= 0 || n > 65535) {
            throw new GeoTiffException("Die Datei ist beschädigt: Ein Verzeichnis nennt " + n + " Felder");
        }
        ByteBuffer b = src.read(offset + countSize, n * entrySize + pointerSize);
        for (int i = 0; i < n; i++) {
            int p = i * entrySize;
            int tag = b.getShort(p) & 0xFFFF;
            int type = b.getShort(p + 2) & 0xFFFF;
            long count = big ? b.getLong(p + 4) : b.getInt(p + 4) & 0xFFFFFFFFL;
            if (type >= SIZE.length || SIZE[type] == 0 || count < 0) {
                continue; // unbekannter Feldtyp: laut TIFF-Norm überspringen
            }
            int valueAt = p + (big ? 12 : 8);
            boolean inline = count <= pointerSize / SIZE[type];
            long where = inline ? offset + countSize + valueAt
                    : big ? b.getLong(valueAt) : b.getInt(valueAt) & 0xFFFFFFFFL;
            ifd.fields.putIfAbsent(tag, new Field(type, count, where));
        }
        int p = (int) (n * entrySize);
        ifd.next = big ? b.getLong(p) : b.getInt(p) & 0xFFFFFFFFL;
        return ifd;
    }

    long next() { return next; }

    boolean has(int tag) { return fields.containsKey(tag); }

    long count(int tag) {
        Field f = fields.get(tag);
        return f == null ? 0 : f.count;
    }

    private ByteBuffer data(int tag, Field f) throws IOException {
        if (f.count > src.length()) {
            throw new GeoTiffException("Die Datei ist beschädigt: Feld " + tag + " nennt " + f.count + " Werte");
        }
        return src.read(f.offset, f.count * SIZE[f.type]);
    }

    /** Ganze Zahlen; ein fehlendes Feld ergibt ein leeres Feld. */
    long[] longs(int tag) throws IOException {
        Field f = fields.get(tag);
        if (f == null) {
            return new long[0];
        }
        ByteBuffer b = data(tag, f);
        long[] out = new long[(int) f.count];
        for (int i = 0; i < out.length; i++) {
            out[i] = switch (f.type) {
                case 1, 2, 7 -> b.get(i) & 0xFF;
                case 6 -> b.get(i);
                case 3 -> b.getShort(2 * i) & 0xFFFF;
                case 8 -> b.getShort(2 * i);
                case 4, 13 -> b.getInt(4 * i) & 0xFFFFFFFFL;
                case 9 -> b.getInt(4 * i);
                case 16, 17, 18 -> b.getLong(8 * i);
                default -> throw new GeoTiffException("Die Datei ist beschädigt: Feld " + tag + " ist keine ganze Zahl");
            };
        }
        return out;
    }

    long first(int tag, long fallback) throws IOException {
        long[] v = longs(tag);
        return v.length == 0 ? fallback : v[0];
    }

    double[] doubles(int tag) throws IOException {
        Field f = fields.get(tag);
        if (f == null) {
            return new double[0];
        }
        if (f.type != 5 && f.type != 10 && f.type != 11 && f.type != 12) {
            long[] v = longs(tag);
            double[] out = new double[v.length];
            for (int i = 0; i < v.length; i++) {
                out[i] = v[i];
            }
            return out;
        }
        ByteBuffer b = data(tag, f);
        double[] out = new double[(int) f.count];
        for (int i = 0; i < out.length; i++) {
            out[i] = switch (f.type) {
                case 11 -> b.getFloat(4 * i);
                case 12 -> b.getDouble(8 * i);
                case 5 -> (b.getInt(8 * i) & 0xFFFFFFFFL) / (double) (b.getInt(8 * i + 4) & 0xFFFFFFFFL);
                default -> b.getInt(8 * i) / (double) b.getInt(8 * i + 4);
            };
        }
        return out;
    }

    byte[] bytes(int tag) throws IOException {
        Field f = fields.get(tag);
        return f == null ? new byte[0] : data(tag, f).array();
    }

    /** Text ohne abschließende Nullen oder {@code null}. UTF-8, wie GDAL schreibt; sonst Latin-1. */
    String text(int tag) throws IOException {
        if (!has(tag)) {
            return null;
        }
        byte[] b = bytes(tag);
        int n = 0;
        while (n < b.length && b[n] != 0) {
            n++;
        }
        String s = new String(b, 0, n, StandardCharsets.UTF_8);
        return s.indexOf('\uFFFD') >= 0 ? new String(b, 0, n, StandardCharsets.ISO_8859_1) : s;
    }
}
