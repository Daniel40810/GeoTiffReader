package com.dan.geotiff;

import java.io.Closeable;
import java.io.EOFException;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;

/**
 * Wahlfreier Zugriff auf die Bytes einer TIFF-Datei in ihrer Byte-Reihenfolge.
 * Jeder Lesezugriff nennt seine Stelle selbst, deshalb dürfen mehrere Threads
 * gleichzeitig lesen.
 */
final class TiffSource implements Closeable {

    private final FileChannel channel;
    private final Path path;
    private final long length;
    private final ByteOrder order;
    private final boolean bigTiff;
    private final long firstIfd;

    private TiffSource(FileChannel channel, Path path, long length, ByteOrder order, boolean bigTiff, long firstIfd) {
        this.channel = channel;
        this.path = path;
        this.length = length;
        this.order = order;
        this.bigTiff = bigTiff;
        this.firstIfd = firstIfd;
    }

    static TiffSource open(Path path) throws IOException {
        if (!Files.exists(path)) {
            throw new GeoTiffException("Datei nicht gefunden: " + path);
        }
        if (Files.isDirectory(path)) {
            throw new GeoTiffException("Das ist ein Ordner, keine Datei: " + path);
        }
        FileChannel ch;
        try {
            ch = FileChannel.open(path, StandardOpenOption.READ);
        } catch (IOException ex) {
            throw new GeoTiffException("Datei lässt sich nicht öffnen: " + path + " (" + ex.getMessage() + ")", ex);
        }
        try {
            long length = ch.size();
            if (length < 8) {
                throw new GeoTiffException("Kein TIFF: Die Datei " + path.getFileName() + " ist nur " + length + " Byte lang");
            }
            ByteBuffer head = ByteBuffer.allocate((int) Math.min(16, length));
            fill(ch, head, 0);
            head.flip();
            ByteOrder order;
            if (head.get(0) == 'I' && head.get(1) == 'I') {
                order = ByteOrder.LITTLE_ENDIAN;
            } else if (head.get(0) == 'M' && head.get(1) == 'M') {
                order = ByteOrder.BIG_ENDIAN;
            } else {
                throw new GeoTiffException("Kein TIFF: " + path.getFileName() + " beginnt nicht mit der Kennung II oder MM");
            }
            head.order(order);
            int magic = head.getShort(2) & 0xFFFF;
            if (magic == 42) {
                return new TiffSource(ch, path, length, order, false, head.getInt(4) & 0xFFFFFFFFL);
            }
            if (magic == 43 && length >= 16 && head.getShort(4) == 8) {
                return new TiffSource(ch, path, length, order, true, head.getLong(8));
            }
            throw new GeoTiffException("Kein TIFF: " + path.getFileName() + " hat die unbekannte Kennzahl " + magic);
        } catch (IOException | RuntimeException ex) {
            ch.close();
            throw ex;
        }
    }

    Path path() { return path; }
    long length() { return length; }
    ByteOrder order() { return order; }
    boolean isBigTiff() { return bigTiff; }
    long firstIfd() { return firstIfd; }

    /** Liest genau {@code size} Bytes ab {@code offset}; der Puffer hat die Byte-Reihenfolge der Datei. */
    ByteBuffer read(long offset, long size) throws IOException {
        if (offset < 0 || size < 0 || offset > length || size > length - offset) {
            throw new GeoTiffException("Die Datei ist unvollständig: Sie verweist auf Byte " + (offset + size)
                    + ", ist aber nur " + length + " Byte lang");
        }
        if (size > Integer.MAX_VALUE - 16) {
            throw new GeoTiffException("Ein Datenblock ist mit " + size + " Byte zu groß");
        }
        ByteBuffer buf = ByteBuffer.allocate((int) size).order(order);
        try {
            fill(channel, buf, offset);
        } catch (EOFException ex) {
            throw new GeoTiffException("Die Datei wurde während des Lesens kürzer: " + path.getFileName(), ex);
        }
        buf.flip();
        return buf;
    }

    private static void fill(FileChannel ch, ByteBuffer buf, long offset) throws IOException {
        long pos = offset;
        while (buf.hasRemaining()) {
            int n = ch.read(buf, pos);
            if (n < 0) {
                throw new EOFException();
            }
            pos += n;
        }
    }

    @Override
    public void close() throws IOException {
        channel.close();
    }
}
