package com.dan.geotiff;

import java.util.Arrays;

/**
 * Entpackt Zstandard nach RFC 8878, in reinem Java. Wörterbücher kommen in
 * TIFF-Dateien nicht vor und werden nicht unterstützt; die Prüfsumme am Ende
 * eines Rahmens wird überlesen.
 */
final class Zstd {

    private static final int[] LL_BASE = {0, 1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13, 14, 15, 16, 18, 20, 22, 24, 28, 32, 40, 48,
        64, 128, 256, 512, 1024, 2048, 4096, 8192, 16384, 32768, 65536};
    private static final int[] LL_BITS = {0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 1, 1, 1, 1, 2, 2, 3, 3, 4, 6, 7, 8, 9, 10, 11,
        12, 13, 14, 15, 16};
    private static final int[] ML_BASE = {3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13, 14, 15, 16, 17, 18, 19, 20, 21, 22, 23, 24, 25, 26, 27,
        28, 29, 30, 31, 32, 33, 34, 35, 37, 39, 41, 43, 47, 51, 59, 67, 83, 99, 131, 259, 515, 1027, 2051, 4099, 8195, 16387, 32771,
        65539};
    private static final int[] ML_BITS = {0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0,
        1, 1, 1, 1, 2, 2, 3, 3, 4, 4, 5, 7, 8, 9, 10, 11, 12, 13, 14, 15, 16};

    private static final FseTable LL_DEFAULT = FseTable.build(new int[] {4, 3, 2, 2, 2, 2, 2, 2, 2, 2, 2, 2, 2, 1, 1, 1, 2, 2, 2, 2, 2,
        2, 2, 2, 2, 3, 2, 1, 1, 1, 1, 1, -1, -1, -1, -1}, 36, 6);
    private static final FseTable OF_DEFAULT = FseTable.build(new int[] {1, 1, 1, 1, 1, 1, 2, 2, 2, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1,
        1, 1, 1, -1, -1, -1, -1, -1}, 29, 5);
    private static final FseTable ML_DEFAULT = FseTable.build(new int[] {1, 4, 3, 2, 2, 2, 2, 2, 2, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1,
        1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, -1, -1, -1, -1, -1, -1, -1}, 53, 6);

    private final byte[] src;
    private int p;
    private byte[] out;
    private int n;

    // gilt je Rahmen über mehrere Blöcke hinweg
    private Huffman huffman;
    private FseTable llTable;
    private FseTable ofTable;
    private FseTable mlTable;
    private final int[] rep = new int[3];
    private int frameStart;

    private Zstd(byte[] src, int expected) {
        this.src = src;
        this.out = new byte[expected];
    }

    static byte[] decode(byte[] src, int expected) throws GeoTiffException {
        Zstd z = new Zstd(src, expected);
        try {
            while (z.p + 4 <= src.length && z.n < expected) {
                z.frame();
            }
        } catch (IndexOutOfBoundsException | NegativeArraySizeException ex) {
            throw new GeoTiffException("Ein Datenblock ist beschädigt (ZSTD)", ex);
        }
        if (z.n < expected) {
            throw new GeoTiffException("Ein Datenblock ist beschädigt: " + z.n + " statt " + expected + " Byte entpackt");
        }
        return z.out;
    }

    private static GeoTiffException broken(String what) {
        return new GeoTiffException("Ein Datenblock ist beschädigt (ZSTD: " + what + ")");
    }

    private int u8() {
        return src[p++] & 0xFF;
    }

    private long le(int bytes) {
        long v = 0;
        for (int i = 0; i < bytes; i++) {
            v |= (long) (src[p++] & 0xFF) << 8 * i;
        }
        return v;
    }

    private void need(int more) {
        if (n + more > out.length) {
            out = Arrays.copyOf(out, Math.max(n + more, out.length * 2));
        }
    }

    private void frame() throws GeoTiffException {
        long magic = le(4);
        if ((magic & 0xFFFFFFF0L) == 0x184D2A50L) {
            p += (int) le(4);
            return;
        }
        if (magic != 0xFD2FB528L) {
            throw broken("Kennung fehlt");
        }
        int d = u8();
        boolean single = (d >> 5 & 1) == 1;
        if (!single) {
            p++; // Fenstergröße: hier ohne Belang, die Ausgabe liegt ganz im Speicher
        }
        int dict = new int[] {0, 1, 2, 4}[d & 3];
        if (le(dict) != 0) {
            throw broken("Wörterbuch verlangt");
        }
        p += new int[] {single ? 1 : 0, 2, 4, 8}[d >> 6];
        huffman = null;
        llTable = null;
        ofTable = null;
        mlTable = null;
        rep[0] = 1;
        rep[1] = 4;
        rep[2] = 8;
        frameStart = n;
        boolean last;
        do {
            int h = (int) le(3);
            last = (h & 1) == 1;
            int size = h >> 3;
            switch (h >> 1 & 3) {
                case 0 -> {
                    need(size);
                    System.arraycopy(src, p, out, n, size);
                    p += size;
                    n += size;
                }
                case 1 -> {
                    need(size);
                    Arrays.fill(out, n, n + size, src[p++]);
                    n += size;
                }
                case 2 -> {
                    int end = p + size;
                    block(end);
                    p = end;
                }
                default -> throw broken("Blockart");
            }
        } while (!last);
        if ((d >> 2 & 1) == 1) {
            p += 4;
        }
    }

    // ------------------------------------------------------------------ Block

    private void block(int end) throws GeoTiffException {
        byte[] lit = literals();
        int count = u8();
        if (count >= 128) {
            count = count < 255 ? (count - 128 << 8) + u8() : (int) le(2) + 0x7F00;
        }
        if (count == 0) {
            need(lit.length);
            System.arraycopy(lit, 0, out, n, lit.length);
            n += lit.length;
            return;
        }
        int modes = u8();
        llTable = table(modes >> 6 & 3, LL_DEFAULT, llTable, 36, 9);
        ofTable = table(modes >> 4 & 3, OF_DEFAULT, ofTable, 32, 8);
        mlTable = table(modes >> 2 & 3, ML_DEFAULT, mlTable, 53, 9);

        BackwardBits in = new BackwardBits(src, p, end);
        int ll = (int) in.read(llTable.log);
        int of = (int) in.read(ofTable.log);
        int ml = (int) in.read(mlTable.log);
        int litPos = 0;
        for (int i = 0; i < count; i++) {
            int ofCode = ofTable.symbol[of];
            int mlCode = mlTable.symbol[ml];
            int llCode = llTable.symbol[ll];
            long ofValue = (1L << ofCode) + in.read(ofCode);
            int match = ML_BASE[mlCode] + (int) in.read(ML_BITS[mlCode]);
            int run = LL_BASE[llCode] + (int) in.read(LL_BITS[llCode]);
            if (i < count - 1) {
                ll = llTable.base[ll] + (int) in.read(llTable.bits[ll]);
                ml = mlTable.base[ml] + (int) in.read(mlTable.bits[ml]);
                of = ofTable.base[of] + (int) in.read(ofTable.bits[of]);
            }
            int offset = offset(ofValue, run);
            need(run + match);
            System.arraycopy(lit, litPos, out, n, run);
            litPos += run;
            n += run;
            int from = n - offset;
            if (offset <= 0 || from < frameStart) {
                throw broken("Rückverweis");
            }
            if (offset >= match) {
                System.arraycopy(out, from, out, n, match);
            } else {
                for (int k = 0; k < match; k++) {
                    out[n + k] = out[from + k];
                }
            }
            n += match;
        }
        if (in.remaining() != 0) {
            throw broken("Folgen");
        }
        int rest = lit.length - litPos;
        need(rest);
        System.arraycopy(lit, litPos, out, n, rest);
        n += rest;
    }

    /** Löst die drei zuletzt benutzten Abstände auf, auf die kleine Werte verweisen. */
    private int offset(long value, int run) {
        if (value > 3) {
            rep[2] = rep[1];
            rep[1] = rep[0];
            rep[0] = (int) (value - 3);
            return rep[0];
        }
        int idx = (int) value - 1 + (run == 0 ? 1 : 0);
        if (idx == 0) {
            return rep[0];
        }
        int o = idx < 3 ? rep[idx] : rep[0] - 1;
        if (idx > 1) {
            rep[2] = rep[1];
        }
        rep[1] = rep[0];
        rep[0] = o;
        return o;
    }

    private FseTable table(int mode, FseTable fallback, FseTable previous, int maxSymbols, int maxLog) throws GeoTiffException {
        return switch (mode) {
            case 0 -> fallback;
            case 1 -> FseTable.single(u8());
            case 2 -> readFse(maxSymbols, maxLog);
            default -> {
                if (previous == null) {
                    throw broken("Tabelle fehlt");
                }
                yield previous;
            }
        };
    }

    // ------------------------------------------------------------------ Literale

    private byte[] literals() throws GeoTiffException {
        int b0 = src[p] & 0xFF;
        int type = b0 & 3;
        int format = b0 >> 2 & 3;
        if (type < 2) {
            int size;
            if ((format & 1) == 0) {
                size = u8() >> 3;
            } else {
                size = (int) (le(format == 1 ? 2 : 3) >> 4);
            }
            byte[] lit = new byte[size];
            if (type == 0) {
                System.arraycopy(src, p, lit, 0, size);
                p += size;
            } else {
                Arrays.fill(lit, src[p++]);
            }
            return lit;
        }
        int bits = format < 2 ? 10 : format == 2 ? 14 : 18;
        long h = le(format < 2 ? 3 : format == 2 ? 4 : 5) >> 4;
        int regen = (int) (h & (1 << bits) - 1);
        int comp = (int) (h >> bits & (1 << bits) - 1);
        int end = p + comp;
        if (type == 2) {
            huffman = readHuffman();
        } else if (huffman == null) {
            throw broken("Huffman-Tabelle fehlt");
        }
        byte[] lit = new byte[regen];
        if (format == 0) {
            huffman.decode(src, p, end, lit, 0, regen);
        } else {
            int s1 = (int) le(2);
            int s2 = (int) le(2);
            int s3 = (int) le(2);
            int part = (regen + 3) / 4;
            int a = p;
            huffman.decode(src, a, a + s1, lit, 0, part);
            huffman.decode(src, a + s1, a + s1 + s2, lit, part, part);
            huffman.decode(src, a + s1 + s2, a + s1 + s2 + s3, lit, 2 * part, part);
            huffman.decode(src, a + s1 + s2 + s3, end, lit, 3 * part, regen - 3 * part);
        }
        p = end;
        return lit;
    }

    private Huffman readHuffman() throws GeoTiffException {
        int h = u8();
        int[] weight = new int[256];
        int count = 0;
        if (h >= 128) {
            count = h - 127;
            for (int i = 0; i < count; i++) {
                int b = src[p + i / 2] & 0xFF;
                weight[i] = (i & 1) == 0 ? b >> 4 : b & 15;
            }
            p += (count + 1) / 2;
        } else {
            int end = p + h;
            FseTable t = readFse(256, 6);
            BackwardBits in = new BackwardBits(src, p, end);
            int a = (int) in.read(t.log);
            int b = (int) in.read(t.log);
            // zwei Zustände im Wechsel, bis der Strom leer ist
            while (true) {
                weight[count++] = t.symbol[a];
                if (in.remaining() < t.bits[a]) {
                    weight[count++] = t.symbol[b];
                    break;
                }
                a = t.base[a] + (int) in.read(t.bits[a]);
                weight[count++] = t.symbol[b];
                if (in.remaining() < t.bits[b]) {
                    weight[count++] = t.symbol[a];
                    break;
                }
                b = t.base[b] + (int) in.read(t.bits[b]);
            }
            p = end;
        }
        return new Huffman(weight, count);
    }

    /** Liest eine FSE-Tabelle ab der aktuellen Stelle; danach steht {@code p} auf dem nächsten ganzen Byte. */
    private FseTable readFse(int maxSymbols, int maxLog) throws GeoTiffException {
        long bitPos = (long) p * 8;
        int log = (int) forward(bitPos, 4) + 5;
        bitPos += 4;
        if (log > maxLog) {
            throw broken("Tabelle zu groß");
        }
        int remaining = 1 << log;
        int[] norm = new int[maxSymbols];
        int s = 0;
        while (remaining > 0 && s < maxSymbols) {
            int bits = 32 - Integer.numberOfLeadingZeros(remaining + 1);
            int val = (int) forward(bitPos, bits);
            bitPos += bits;
            int lower = (1 << bits - 1) - 1;
            int threshold = (1 << bits) - 1 - (remaining + 1);
            if ((val & lower) < threshold) {
                bitPos--;
                val &= lower;
            } else if (val > lower) {
                val -= threshold;
            }
            int prob = val - 1;
            remaining -= Math.abs(prob);
            norm[s++] = prob;
            if (prob == 0) {
                int repeat;
                do {
                    repeat = (int) forward(bitPos, 2);
                    bitPos += 2;
                    s += repeat;
                } while (repeat == 3);
            }
        }
        if (remaining != 0 || s > maxSymbols) {
            throw broken("Tabelle");
        }
        p = (int) (bitPos + 7 >> 3);
        return FseTable.build(norm, s, log);
    }

    private long forward(long bitPos, int bits) {
        long v = 0;
        for (int i = 0; i < bits; i++) {
            long at = bitPos + i;
            v |= (long) (src[(int) (at >> 3)] >> (int) (at & 7) & 1) << i;
        }
        return v;
    }

    // ------------------------------------------------------------------ Tabellen und Bitstrom

    private static final class FseTable {
        final int log;
        final int[] symbol;
        final int[] bits;
        final int[] base;

        private FseTable(int log) {
            this.log = log;
            symbol = new int[1 << log];
            bits = new int[1 << log];
            base = new int[1 << log];
        }

        static FseTable single(int symbol) {
            FseTable t = new FseTable(0);
            t.symbol[0] = symbol;
            return t;
        }

        static FseTable build(int[] norm, int count, int log) {
            FseTable t = new FseTable(log);
            int size = 1 << log;
            int high = size;
            int[] next = new int[count];
            for (int s = 0; s < count; s++) {
                if (norm[s] == -1) {
                    t.symbol[--high] = s;
                    next[s] = 1;
                }
            }
            int step = (size >> 1) + (size >> 3) + 3;
            int pos = 0;
            for (int s = 0; s < count; s++) {
                if (norm[s] <= 0) {
                    continue;
                }
                next[s] = norm[s];
                for (int i = 0; i < norm[s]; i++) {
                    t.symbol[pos] = s;
                    do {
                        pos = pos + step & size - 1;
                    } while (pos >= high);
                }
            }
            for (int i = 0; i < size; i++) {
                int x = next[t.symbol[i]]++;
                t.bits[i] = log - (31 - Integer.numberOfLeadingZeros(x));
                t.base[i] = (x << t.bits[i]) - size;
            }
            return t;
        }
    }

    private static final class Huffman {
        private final int maxBits;
        private final byte[] symbol;
        private final byte[] bits;

        Huffman(int[] weight, int count) throws GeoTiffException {
            int sum = 0;
            for (int i = 0; i < count; i++) {
                sum += weight[i] > 0 ? 1 << weight[i] - 1 : 0;
            }
            if (sum == 0 || count > 255) {
                throw broken("Huffman-Gewichte");
            }
            maxBits = 32 - Integer.numberOfLeadingZeros(sum);
            int left = (1 << maxBits) - sum;
            if (Integer.bitCount(left) != 1 || maxBits > 11) {
                throw broken("Huffman-Gewichte");
            }
            // Das letzte Gewicht steht nicht im Strom, es füllt die Tabelle auf
            weight[count] = 32 - Integer.numberOfLeadingZeros(left);
            symbol = new byte[1 << maxBits];
            bits = new byte[1 << maxBits];
            int pos = 0;
            for (int w = 1; w <= maxBits; w++) {
                for (int s = 0; s <= count; s++) {
                    if (weight[s] == w) {
                        int len = 1 << w - 1;
                        Arrays.fill(symbol, pos, pos + len, (byte) s);
                        Arrays.fill(bits, pos, pos + len, (byte) (maxBits + 1 - w));
                        pos += len;
                    }
                }
            }
        }

        void decode(byte[] src, int from, int to, byte[] out, int at, int count) throws GeoTiffException {
            BackwardBits in = new BackwardBits(src, from, to);
            for (int i = 0; i < count; i++) {
                int idx = (int) in.peek(maxBits);
                out[at + i] = symbol[idx];
                in.skip(bits[idx]);
            }
            if (in.remaining() != 0) {
                throw broken("Huffman-Strom");
            }
        }
    }

    /** Bitstrom, der von hinten nach vorn gelesen wird; das oberste gesetzte Bit des letzten Bytes markiert den Anfang. */
    private static final class BackwardBits {
        private final byte[] src;
        private final int from;
        private long pos;

        BackwardBits(byte[] src, int from, int to) throws GeoTiffException {
            int last = to > from ? src[to - 1] & 0xFF : 0;
            if (last == 0) {
                throw broken("Bitstrom");
            }
            this.src = src;
            this.from = from;
            this.pos = (long) (to - from) * 8 - (Integer.numberOfLeadingZeros(last) - 24) - 1;
        }

        long remaining() { return pos; }

        void skip(int bits) { pos -= bits; }

        long read(int bits) {
            long v = peek(bits);
            pos -= bits;
            return v;
        }

        /** Die nächsten Bits, ohne weiterzurücken; vor dem Anfang stehen Nullen. */
        long peek(int bits) {
            if (bits == 0) {
                return 0;
            }
            long start = pos - bits;
            int shift = 0;
            if (start < 0) {
                shift = (int) Math.min(63, -start);
                start = 0;
                if (pos <= 0) {
                    return 0;
                }
            }
            int at = from + (int) (start >> 3);
            int skip = (int) (start & 7);
            long v = 0;
            int bytes = Math.min(8, src.length - at);
            for (int i = 0; i < bytes && i * 8 < skip + bits; i++) {
                v |= (long) (src[at + i] & 0xFF) << 8 * i;
            }
            v >>>= skip;
            int take = bits - shift;
            return (v & (1L << take) - 1) << shift;
        }
    }
}
