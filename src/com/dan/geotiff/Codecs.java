package com.dan.geotiff;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Iterator;
import java.util.Arrays;
import java.util.zip.DataFormatException;
import java.util.zip.Deflater;
import java.util.zip.Inflater;

import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.stream.ImageInputStream;
import java.awt.image.Raster;

/** Die Kompressionsverfahren von TIFF und die Vorhersage (Predictor), in beide Richtungen. */
final class Codecs {

    static final int NONE = 1;
    static final int LZW = 5;
    static final int JPEG = 7;
    static final int DEFLATE = 8;
    static final int DEFLATE_OLD = 32946;
    static final int PACKBITS = 32773;
    static final int ZSTD = 50000;

    private Codecs() { }

    static boolean isBuiltIn(int code) {
        return switch (code) {
            case NONE, LZW, JPEG, DEFLATE, DEFLATE_OLD, PACKBITS, ZSTD -> true;
            default -> false;
        };
    }

    static String name(int code) {
        return switch (code) {
            case NONE -> "keine";
            case 2, 3, 4 -> "CCITT Fax (Gruppe " + (code == 4 ? "4" : "3") + ")";
            case LZW -> "LZW";
            case 6 -> "JPEG (altes Verfahren)";
            case JPEG -> "JPEG";
            case DEFLATE, DEFLATE_OLD -> "Deflate";
            case PACKBITS -> "PackBits";
            case 34712 -> "JPEG 2000";
            case 34887 -> "LERC";
            case 34925 -> "LZMA";
            case ZSTD -> "ZSTD";
            case 50001 -> "WebP";
            case 50002, 52546 -> "JPEG XL";
            default -> "Verfahren " + code;
        };
    }

    /** Entpackt einen Block auf mindestens {@code expected} Bytes (nicht für JPEG). */
    static byte[] decode(int code, byte[] src, int expected) throws IOException {
        return switch (code) {
            case NONE -> src;
            case LZW -> lzw(src, expected);
            case DEFLATE, DEFLATE_OLD -> deflate(src, expected);
            case PACKBITS -> packBits(src, expected);
            case ZSTD -> Zstd.decode(src, expected);
            default -> throw GeoTiffException.unsupported("Die Kompression " + name(code) + " ist nicht eingebaut");
        };
    }

    private static byte[] deflate(byte[] src, int expected) throws IOException {
        Inflater inf = new Inflater();
        try {
            inf.setInput(src);
            byte[] out = new byte[expected];
            int n = 0;
            while (n < expected && !inf.finished()) {
                int k = inf.inflate(out, n, expected - n);
                if (k == 0 && (inf.needsInput() || inf.needsDictionary())) {
                    break;
                }
                n += k;
            }
            return check(out, n, expected);
        } catch (DataFormatException ex) {
            throw new GeoTiffException("Ein Datenblock ist beschädigt (Deflate: " + ex.getMessage() + ")", ex);
        } finally {
            inf.end();
        }
    }

    private static byte[] packBits(byte[] src, int expected) throws IOException {
        byte[] out = new byte[expected];
        int n = 0;
        int p = 0;
        while (n < expected && p < src.length) {
            int c = src[p++];
            if (c >= 0) {
                int len = Math.min(c + 1, Math.min(expected - n, src.length - p));
                System.arraycopy(src, p, out, n, len);
                p += c + 1;
                n += len;
            } else if (c != -128 && p < src.length) {
                int len = Math.min(1 - c, expected - n);
                java.util.Arrays.fill(out, n, n + len, src[p++]);
                n += len;
            }
        }
        return check(out, n, expected);
    }

    /** LZW nach TIFF 6.0: höchstes Bit zuerst, Codebreite wächst einen Schritt früher als bei GIF. */
    private static byte[] lzw(byte[] src, int expected) throws IOException {
        if (src.length >= 2 && src[0] == 0 && (src[1] & 1) == 1) {
            throw GeoTiffException.unsupported("Die Datei nutzt das veraltete LZW mit umgekehrter Bitfolge");
        }
        byte[] out = new byte[expected];
        int[] prefix = new int[4096];
        int[] length = new int[4096];
        byte[] suffix = new byte[4096];
        byte[] firstByte = new byte[4096];
        for (int i = 0; i < 256; i++) {
            suffix[i] = (byte) i;
            firstByte[i] = (byte) i;
            length[i] = 1;
        }
        int next = 258;
        int width = 9;
        int old = -1;
        int n = 0;
        long bits = 0;
        int have = 0;
        int p = 0;
        while (n < expected) {
            while (have < width && p < src.length) {
                bits = bits << 8 | src[p++] & 0xFF;
                have += 8;
            }
            if (have < width) {
                break;
            }
            int code = (int) (bits >>> have - width) & (1 << width) - 1;
            have -= width;
            if (code == 257) {
                break;
            }
            if (code == 256) {
                next = 258;
                width = 9;
                old = -1;
                continue;
            }
            if (old < 0) {
                if (code > 255) {
                    throw new GeoTiffException("Ein Datenblock ist beschädigt (LZW: ungültiger erster Code)");
                }
                out[n++] = (byte) code;
                old = code;
                continue;
            }
            if (code > next || code == next && next > 4095) {
                throw new GeoTiffException("Ein Datenblock ist beschädigt (LZW: ungültiger Code)");
            }
            if (next < 4096) {
                // neuer Eintrag: alter Text plus erstes Zeichen des neuen; bei code == next ist es das des alten
                prefix[next] = old;
                length[next] = length[old] + 1;
                firstByte[next] = firstByte[old];
                suffix[next] = code == next ? firstByte[old] : firstByte[code];
            }
            int len = length[code];
            int end = n + len;
            int c = code;
            for (int i = end - 1; i >= n; i--) {
                if (i < expected) {
                    out[i] = suffix[c];
                }
                c = prefix[c];
            }
            n = Math.min(end, expected);
            if (next < 4096) {
                next++;
            }
            if (next >= (1 << width) - 1 && width < 12) {
                width++;
            }
            old = code;
        }
        return check(out, n, expected);
    }

    private static byte[] check(byte[] out, int got, int expected) throws IOException {
        if (got < expected) {
            throw new GeoTiffException("Ein Datenblock ist beschädigt: " + got + " statt " + expected + " Byte entpackt");
        }
        return out;
    }

    // ------------------------------------------------------------------ JPEG

    /**
     * Entpackt einen JPEG-Block in 8-Bit-Werte, Bänder je Zelle hintereinander.
     *
     * @param tables gemeinsame Tabellen aus dem Feld JPEGTables oder leer
     * @param yCbCr  Farben liegen als Helligkeit und Farbdifferenz vor und werden in RGB umgerechnet (wie bei GDAL)
     */
    static byte[] jpeg(byte[] src, byte[] tables, int width, int rows, int bands, boolean yCbCr) throws IOException {
        byte[] full = src;
        if (tables.length > 4) {
            // Tabellen ohne ihr Ende-Zeichen vor die Daten ohne deren Anfangs-Zeichen setzen
            full = new byte[tables.length - 2 + src.length - 2];
            System.arraycopy(tables, 0, full, 0, tables.length - 2);
            System.arraycopy(src, 2, full, tables.length - 2, src.length - 2);
        }
        Iterator<ImageReader> it = ImageIO.getImageReadersByFormatName("jpeg");
        if (!it.hasNext()) {
            throw GeoTiffException.unsupported("Dieses Java bringt keinen JPEG-Leser mit");
        }
        ImageReader reader = it.next();
        Raster r;
        try (ImageInputStream in = ImageIO.createImageInputStream(new ByteArrayInputStream(full))) {
            reader.setInput(in, true, true);
            r = reader.readRaster(0, null);
        } catch (IOException | RuntimeException ex) {
            throw GeoTiffException.unsupported("Ein JPEG-Block lässt sich nicht entpacken (" + ex.getMessage() + ")");
        } finally {
            reader.dispose();
        }
        if (r.getWidth() < width || r.getHeight() < rows || r.getNumBands() < bands) {
            throw new GeoTiffException("Ein JPEG-Block ist kleiner als erwartet: " + r.getWidth() + " × " + r.getHeight());
        }
        int[] px = r.getPixels(r.getMinX(), r.getMinY(), r.getWidth(), rows, (int[]) null);
        int nb = r.getNumBands();
        byte[] out = new byte[width * rows * bands];
        for (int y = 0; y < rows; y++) {
            int s = y * r.getWidth() * nb;
            int o = y * width * bands;
            for (int x = 0; x < width; x++, s += nb, o += bands) {
                if (yCbCr && bands >= 3) {
                    double l = px[s];
                    double cb = px[s + 1] - 128;
                    double cr = px[s + 2] - 128;
                    out[o] = clamp(l + 1.402 * cr);
                    out[o + 1] = clamp(l - 0.344136 * cb - 0.714136 * cr);
                    out[o + 2] = clamp(l + 1.772 * cb);
                    for (int b = 3; b < bands; b++) {
                        out[o + b] = (byte) px[s + b];
                    }
                } else {
                    for (int b = 0; b < bands; b++) {
                        out[o + b] = (byte) px[s + b];
                    }
                }
            }
        }
        return out;
    }

    private static byte clamp(double v) {
        return (byte) (v <= 0 ? 0 : v >= 255 ? 255 : (int) (v + 0.5));
    }

    // ------------------------------------------------------------------ Predictor

    /** Predictor 2: Jeder Wert ist die Differenz zum Vorgänger desselben Bandes. */
    static void undoHorizontal(byte[] data, ByteOrder order, int rows, int rowBytes, int stride, int bits) throws IOException {
        if (bits != 8 && bits != 16 && bits != 32 && bits != 64) {
            throw GeoTiffException.unsupported("Predictor 2 mit " + bits + " Bit je Wert wird nicht unterstützt");
        }
        ByteBuffer b = ByteBuffer.wrap(data).order(order);
        int size = bits / 8;
        int back = stride * size;
        for (int y = 0; y < rows; y++) {
            int start = y * rowBytes;
            int end = start + rowBytes;
            switch (bits) {
                case 8:
                    for (int p = start + back; p < end; p++) {
                        data[p] += data[p - back];
                    }
                    break;
                case 16:
                    for (int p = start + back; p + 1 < end; p += 2) {
                        b.putShort(p, (short) (b.getShort(p) + b.getShort(p - back)));
                    }
                    break;
                case 32:
                    for (int p = start + back; p + 3 < end; p += 4) {
                        b.putInt(p, b.getInt(p) + b.getInt(p - back));
                    }
                    break;
                default:
                    for (int p = start + back; p + 7 < end; p += 8) {
                        b.putLong(p, b.getLong(p) + b.getLong(p - back));
                    }
                    break;
            }
        }
    }

    /**
     * Predictor 3 für Kommazahlen: Die Bytes jeder Zeile liegen nach ihrer
     * Wertigkeit sortiert und als Differenzen vor. Das Ergebnis steht
     * unabhängig von der Datei mit dem höchsten Byte zuerst.
     */
    static void undoFloat(byte[] data, int rows, int rowBytes, int stride, int bits) {
        int size = bits / 8;
        int count = rowBytes / size;
        byte[] tmp = new byte[rowBytes];
        for (int y = 0; y < rows; y++) {
            int start = y * rowBytes;
            for (int p = start + stride; p < start + rowBytes; p++) {
                data[p] += data[p - stride];
            }
            System.arraycopy(data, start, tmp, 0, rowBytes);
            for (int i = 0; i < count; i++) {
                for (int k = 0; k < size; k++) {
                    data[start + i * size + k] = tmp[k * count + i];
                }
            }
        }
    }

    // ------------------------------------------------------------------ Schreiben

    /** Packt die ersten {@code length} Bytes; ohne Kompression kommt eine Kopie zurück. */
    static byte[] encode(int code, byte[] src, int length) {
        return switch (code) {
            case NONE -> Arrays.copyOf(src, length);
            case DEFLATE -> pack(src, length);
            case LZW -> lzwPack(src, length);
            default -> throw new IllegalArgumentException("Zum Schreiben nicht eingebaut: " + name(code));
        };
    }

    /** Stufe 6 wie bei GDAL: kaum größer als die stärkste, aber deutlich schneller. */
    private static byte[] pack(byte[] src, int length) {
        Deflater d = new Deflater(6);
        try {
            d.setInput(src, 0, length);
            d.finish();
            byte[] out = new byte[Math.max(64, length / 2)];
            int n = 0;
            while (!d.finished()) {
                if (n == out.length) {
                    out = Arrays.copyOf(out, out.length * 2);
                }
                n += d.deflate(out, n, out.length - n);
            }
            return Arrays.copyOf(out, n);
        } finally {
            d.end();
        }
    }

    /**
     * LZW wie in libtiff: Codes mit 9 bis 12 Bit, das höchste Bit zuerst, und die Breite wächst einen Code früher, als
     * die Tabelle es verlangt („early change“).
     */
    private static byte[] lzwPack(byte[] src, int length) {
        Bits out = new Bits(length / 2 + 16);
        int[] keys = new int[8192];
        short[] codes = new short[8192];
        Arrays.fill(keys, -1);
        int width = 9;
        int next = 258;
        out.put(256, width);
        if (length == 0) {
            out.put(257, width);
            return out.bytes();
        }
        int prefix = src[0] & 0xFF;
        for (int i = 1; i < length; i++) {
            int c = src[i] & 0xFF;
            int key = prefix << 8 | c;
            int slot = (key * 0x9E3779B1) >>> 19;
            while (keys[slot] >= 0 && keys[slot] != key) {
                slot = (slot + 1) & 8191;
            }
            if (keys[slot] == key) {
                prefix = codes[slot];
                continue;
            }
            out.put(prefix, width);
            keys[slot] = key;
            codes[slot] = (short) next++;
            if (next == 4094) {
                out.put(256, width);
                Arrays.fill(keys, -1);
                next = 258;
                width = 9;
            } else if (next > (1 << width) - 1) {
                width++;
            }
            prefix = c;
        }
        out.put(prefix, width);
        // Der Leser legt nach dem letzten Code noch einen Eintrag an und liest das Ende darum vielleicht schon breiter
        next++;
        if (next == 4094) {
            out.put(256, width);
            width = 9;
        } else if (next > (1 << width) - 1) {
            width++;
        }
        out.put(257, width);
        return out.bytes();
    }

    /** Sammelt Codes, das höchste Bit zuerst. */
    private static final class Bits {
        private byte[] data;
        private int bytes;
        private long pending;
        private int count;

        Bits(int capacity) {
            data = new byte[capacity];
        }

        void put(int code, int width) {
            pending = pending << width | code;
            count += width;
            while (count >= 8) {
                if (bytes == data.length) {
                    data = Arrays.copyOf(data, data.length * 2);
                }
                count -= 8;
                data[bytes++] = (byte) (pending >>> count);
            }
        }

        byte[] bytes() {
            byte[] out = Arrays.copyOf(data, bytes + (count > 0 ? 1 : 0));
            if (count > 0) {
                out[bytes] = (byte) (pending << (8 - count));
            }
            return out;
        }
    }

    /** Predictor 2 rückwärts: Jeder Wert wird zur Differenz zum Vorgänger desselben Bandes; die Bytes liegen niederwertig zuerst. */
    static void applyHorizontal(byte[] data, int rows, int rowBytes, int stride, int bits) {
        ByteBuffer b = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN);
        int size = bits / 8;
        int back = stride * size;
        for (int y = 0; y < rows; y++) {
            int start = y * rowBytes;
            for (int p = start + rowBytes - size; p >= start + back; p -= size) {
                switch (size) {
                    case 1 -> data[p] -= data[p - back];
                    case 2 -> b.putShort(p, (short) (b.getShort(p) - b.getShort(p - back)));
                    case 4 -> b.putInt(p, b.getInt(p) - b.getInt(p - back));
                    default -> b.putLong(p, b.getLong(p) - b.getLong(p - back));
                }
            }
        }
    }

    /** Predictor 3 rückwärts, wie {@code fpDiff} in libtiff: erst nach Wertigkeit sortieren, dann Differenzen der Bytes. */
    static void applyFloat(byte[] data, int rows, int rowBytes, int stride, int bits) {
        int size = bits / 8;
        int count = rowBytes / size;
        byte[] tmp = new byte[rowBytes];
        for (int y = 0; y < rows; y++) {
            int start = y * rowBytes;
            System.arraycopy(data, start, tmp, 0, rowBytes);
            for (int i = 0; i < count; i++) {
                for (int k = 0; k < size; k++) {
                    data[start + (size - 1 - k) * count + i] = tmp[i * size + k];
                }
            }
            for (int p = start + rowBytes - 1; p >= start + stride; p--) {
                data[p] -= data[p - stride];
            }
        }
    }
}
