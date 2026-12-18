package com.dan.geotiff;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.TreeMap;

/**
 * Ein Bildverzeichnis beim Schreiben: Felder sammeln, den Platz dafür
 * berechnen und an einer festen Stelle ablegen. Werte, die nicht in den
 * Eintrag passen, folgen direkt hinter dem Verzeichnis, jeder auf gerader
 * Stelle. Geschrieben wird immer mit dem niederwertigen Byte zuerst.
 */
final class IfdWriter {

    static final int ASCII = 2;
    static final int SHORT = 3;
    static final int LONG = 4;
    static final int DOUBLE = 12;
    /** Steht für LONG im klassischen TIFF und LONG8 in BigTIFF; gemeint sind Stellen in der Datei. */
    private static final int OFFSET = -1;
    private static final int LONG8 = 16;

    private record Field(int type, int count, Object values) { }

    private final TreeMap<Integer, Field> fields = new TreeMap<>();

    void shorts(int tag, int... values) {
        fields.put(tag, new Field(SHORT, values.length, values));
    }

    void longs(int tag, long... values) {
        fields.put(tag, new Field(LONG, values.length, values));
    }

    /** Stellen in der Datei; ihre Werte stehen vielleicht erst beim Schreiben fest, die Anzahl schon jetzt. */
    void offsets(int tag, long[] values) {
        fields.put(tag, new Field(OFFSET, values.length, values));
    }

    void doubles(int tag, double... values) {
        fields.put(tag, new Field(DOUBLE, values.length, values));
    }

    /** Text als UTF-8 mit abschließender Null, wie GDAL ihn schreibt. */
    void text(int tag, String value) {
        byte[] b = value.getBytes(StandardCharsets.UTF_8);
        byte[] z = java.util.Arrays.copyOf(b, b.length + 1);
        fields.put(tag, new Field(ASCII, z.length, z));
    }

    /** Platz für das Verzeichnis und alle Werte, die nicht in die Einträge passen. */
    long size(boolean big) {
        long n = big ? 8 + 20L * fields.size() + 8 : 2 + 12L * fields.size() + 4;
        for (Field f : fields.values()) {
            long bytes = bytes(f, big);
            if (bytes > (big ? 8 : 4)) {
                n += bytes + (bytes & 1);
            }
        }
        return n;
    }

    private static int width(int type, boolean big) {
        return switch (type) {
            case ASCII -> 1;
            case SHORT -> 2;
            case LONG -> 4;
            case DOUBLE -> 8;
            default -> big ? 8 : 4;
        };
    }

    private static long bytes(Field f, boolean big) {
        return (long) width(f.type, big) * f.count;
    }

    /**
     * Legt das Verzeichnis ab.
     *
     * @param out  Puffer, dessen Stelle 0 der Stelle {@code base} in der Datei entspricht
     * @param at   Stelle des Verzeichnisses in der Datei
     * @param next Stelle des nächsten Verzeichnisses oder 0
     */
    void write(ByteBuffer out, long base, long at, long next, boolean big) {
        ByteBuffer b = out.duplicate().order(ByteOrder.LITTLE_ENDIAN);
        int p = (int) (at - base);
        b.position(p);
        int head = big ? 8 : 2;
        int entry = big ? 20 : 12;
        long extra = at + head + (long) entry * fields.size() + (big ? 8 : 4);
        if (big) {
            b.putLong(fields.size());
        } else {
            b.putShort((short) fields.size());
        }
        for (var e : fields.entrySet()) {
            Field f = e.getValue();
            int type = f.type == OFFSET ? (big ? LONG8 : LONG) : f.type;
            b.putShort((short) (int) e.getKey());
            b.putShort((short) type);
            if (big) {
                b.putLong(f.count);
            } else {
                b.putInt(f.count);
            }
            long bytes = bytes(f, big);
            int slot = big ? 8 : 4;
            if (bytes <= slot) {
                int here = b.position();
                values(b, f, big);
                b.position(here + slot);
            } else {
                int here = b.position();
                if (big) {
                    b.putLong(extra);
                } else {
                    b.putInt((int) extra);
                }
                b.position((int) (extra - base));
                values(b, f, big);
                extra += bytes + (bytes & 1);
                b.position(here + slot);
            }
        }
        if (big) {
            b.putLong(next);
        } else {
            b.putInt((int) next);
        }
    }

    private static void values(ByteBuffer b, Field f, boolean big) {
        switch (f.type) {
            case ASCII -> b.put((byte[]) f.values);
            case SHORT -> {
                for (int v : (int[]) f.values) {
                    b.putShort((short) v);
                }
            }
            case LONG -> {
                for (long v : (long[]) f.values) {
                    b.putInt((int) v);
                }
            }
            case DOUBLE -> {
                for (double v : (double[]) f.values) {
                    b.putDouble(v);
                }
            }
            default -> {
                for (long v : (long[]) f.values) {
                    if (big) {
                        b.putLong(v);
                    } else {
                        b.putInt((int) v);
                    }
                }
            }
        }
    }
}
