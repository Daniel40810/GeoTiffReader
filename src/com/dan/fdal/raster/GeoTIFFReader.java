package com.dan.fdal.raster;

import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.metadata.IIOMetadata;
import javax.imageio.metadata.IIOMetadataNode;
import javax.imageio.stream.ImageInputStream;
import java.awt.image.BufferedImage;
import java.awt.image.Raster;
import java.io.File;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

/**
 * Liest (Geo-)TIFF-Höhenraster (DEM) über {@code javax.imageio}.
 * <p>
 * <b>Wichtig:</b> TIFF-Unterstützung ist seit JDK 9 fest in {@code javax.imageio}
 * eingebaut (JEP 262) - es wird kein externes Plugin/JAR benötigt, solange auf
 * einer JDK9+ JRE gelaufen wird (Kompilierung erfolgt trotzdem mit
 * {@code --release 8}, das betrifft nur die Sprach-/API-Ebene, nicht die
 * zur Laufzeit verfügbaren ImageIO-SPI-Plugins).
 * <p>
 * <b>Bekannte Einschränkung (Phase 1):</b> Volle GeoTIFF-Georeferenzierung
 * (CRS aus GeoKeyDirectoryTag 34735, z.B. EPSG-Code) wird noch nicht
 * aufgelöst. Achsen/Auflösung kommen best-effort aus ModelPixelScale (33550)
 * und ModelTiepoint (33922). Die Höhenwerte selbst sind davon nicht betroffen.
 * <p>
 * <b>Zwei Decode-Pfade, je nach Compression-Tag (259):</b>
 * <ul>
 *   <li><b>Uncompressed (Compression=1), Chunky (PlanarConfiguration=1):</b>
 *       Strips werden direkt per {@link RandomAccessFile} anhand von
 *       StripOffsets/StripByteCounts gelesen und selbst als IEEE-754
 *       Float/Int/UInt interpretiert. Umgeht damit einen bekannten JDK-Bug,
 *       bei dem der eingebaute TIFF-{@code ImageReader.read()}-Pfad
 *       SampleFormat=IEEEFP (Float32) nicht zuverlässig decodiert.</li>
 *   <li><b>Komprimiert (LZW/Deflate/...) oder Planar-getrennt:</b> Fallback
 *       auf den regulären {@code ImageReader.read()}-Pfad. Hinweis:
 *       {@code readRaster()} ist im JDK-TIFF-Plugin nicht implementiert
 *       (wirft immer {@code UnsupportedOperationException}), deshalb wird
 *       hier bewusst {@code read()} (liefert {@link BufferedImage}) genutzt.
 *       Für Float-Sampledaten ist dieser Pfad nicht in jedem Fall
 *       verifiziert korrekt - bei Verdacht auf falsche Werte: Datei in QGIS
 *       ohne Kompression neu exportieren, dann greift der robuste Strip-Pfad.</li>
 * </ul>
 */
public final class GeoTIFFReader {

    // Baseline-TIFF-Tag-Nummern (TIFF 6.0 Spec)
    private static final int TAG_COMPRESSION = 259;
    private static final int TAG_SAMPLES_PER_PIXEL = 277;
    private static final int TAG_BITS_PER_SAMPLE = 258;
    private static final int TAG_PLANAR_CONFIGURATION = 284;
    private static final int TAG_SAMPLE_FORMAT = 339;
    private static final int TAG_ROWS_PER_STRIP = 278;
    private static final int TAG_STRIP_OFFSETS = 273;
    private static final int TAG_STRIP_BYTE_COUNTS = 279;

    // GeoTIFF-spezifische Tags
    private static final int TAG_MODEL_PIXEL_SCALE = 33550;
    private static final int TAG_MODEL_TIEPOINT = 33922;
    private static final int TAG_GDAL_NODATA = 42113;

    private static final int COMPRESSION_NONE = 1;
    private static final int PLANAR_CHUNKY = 1;
    private static final int SAMPLE_FORMAT_IEEE_FLOAT = 3;
    private static final int SAMPLE_FORMAT_SIGNED_INT = 2;

    private GeoTIFFReader() {
        // Utility-Klasse, keine Instanzen
    }

    /** Wie {@link #read(File, Float)}, ohne manuellen NoData-Override. */
    public static RasterDTO read(File file) throws RasterTerrainException {
        return read(file, null);
    }

    /**
     * Liest eine (Geo-)TIFF-Datei und liefert ein {@link RasterDTO} mit
     * Höhenwerten (Band 0) und best-effort Metadaten.
     *
     * @param file            Pfad zur .tif/.tiff-Datei
     * @param noDataOverride  optionaler manueller NoData-Wert (z.B. -9999f),
     *                        falls die Datei keinen GDAL_NODATA-Tag (42113)
     *                        gesetzt hat, aber ein bekannter Sentinel-Wert
     *                        aus Min/Max ausgeschlossen werden soll. Wenn
     *                        {@code null}, wird nur der Tag-Wert genutzt
     *                        (falls vorhanden).
     * @return RasterDTO mit Höhenwerten + Metadaten
     * @throws RasterTerrainException bei I/O- oder Format-Fehlern
     */
    public static RasterDTO read(File file, Float noDataOverride) throws RasterTerrainException {
        if (file == null || !file.exists()) {
            throw new RasterTerrainException("Datei nicht gefunden: " + file);
        }

        try (ImageInputStream iis = ImageIO.createImageInputStream(file)) {
            if (iis == null) {
                throw new RasterTerrainException("Kein ImageInputStream für Datei möglich: " + file);
            }

            Iterator<ImageReader> readers = ImageIO.getImageReaders(iis);
            if (!readers.hasNext()) {
                throw new RasterTerrainException(
                        "Kein ImageIO-Reader für TIFF gefunden. Läuft die JVM mit JDK 9+? Datei: " + file);
            }

            ImageReader reader = readers.next();
            try {
                reader.setInput(iis, true, false);
                int width = reader.getWidth(0);
                int height = reader.getHeight(0);

                IIOMetadata metadata = safeReadMetadata(reader);
                GeoTags geoTags = parseGeoTags(metadata);
                RawTiffInfo raw = parseRawTiffInfo(metadata);

                float[][] heightValues;
                if (raw.canUseDirectStripRead()) {
                    System.err.println("[GeoTIFFReader] Decode-Pfad: DIRECT_STRIP_READ (" + raw + ")");
                    heightValues = readUncompressedStrips(file, width, height, raw);
                } else {
                    System.err.println("[GeoTIFFReader] Decode-Pfad: IMAGEIO_FALLBACK (" + raw + ")");
                    // Fallback: JDK-BufferedImage-Pfad (siehe Klassen-Javadoc zu Einschränkungen)
                    BufferedImage image = reader.read(0, null);
                    Raster raster = image.getRaster();
                    heightValues = extractHeightBand(raster, width, height, raster.getNumBands());
                }

                Float effectiveNoData = noDataOverride != null ? noDataOverride : geoTags.noDataValue;

                float minElevation = Float.MAX_VALUE;
                float maxElevation = -Float.MAX_VALUE;
                for (float[] row : heightValues) {
                    for (float v : row) {
                        if (Float.isNaN(v)) continue;
                        if (effectiveNoData != null && v == effectiveNoData) continue;
                        if (v < minElevation) minElevation = v;
                        if (v > maxElevation) maxElevation = v;
                    }
                }
                if (minElevation > maxElevation) {
                    // Alles war NoData/NaN - vermeide kaputte Range
                    minElevation = 0f;
                    maxElevation = 0f;
                }

                double minX = 0, minY = 0, maxX = width, maxY = height;
                String crs = "UNKNOWN";
                if (geoTags.hasGeoTransform()) {
                    minX = geoTags.originX;
                    maxY = geoTags.originY;
                    maxX = geoTags.originX + width * geoTags.pixelSizeX;
                    minY = geoTags.originY - height * geoTags.pixelSizeY;
                    crs = "GeoTIFF (Tag 34735 nicht aufgelöst, Achsen aus Tiepoint/Scale)";
                }

                RasterMetadataDTO meta = new RasterMetadataDTO(
                        file.getName(), crs,
                        minX, minY, maxX, maxY,
                        minElevation, maxElevation,
                        width, height,
                        effectiveNoData
                );

                return new RasterDTO(heightValues, meta);

            } finally {
                reader.dispose();
            }

        } catch (IOException e) {
            throw new RasterTerrainException("Fehler beim Lesen der TIFF-Datei: " + file, e);
        }
    }

    // ------------------------------------------------------------------
    // Direkter Strip-Decoder (Compression=1, Chunky) - umgeht JDK-Float-Bug
    // ------------------------------------------------------------------

    private static float[][] readUncompressedStrips(File file, int width, int height, RawTiffInfo raw)
            throws IOException {

        ByteOrder byteOrder = detectByteOrder(file);
        int bytesPerSample = raw.bitsPerSample / 8;
        int rowBytes = width * raw.samplesPerPixel * bytesPerSample;

        float[][] values = new float[height][width];

        try (RandomAccessFile raf = new RandomAccessFile(file, "r")) {
            int row = 0;
            for (int strip = 0; strip < raw.stripOffsets.length && row < height; strip++) {
                int rowsInStrip = Math.min(raw.rowsPerStrip, height - row);
                long offset = raw.stripOffsets[strip];

                byte[] buf = new byte[rowsInStrip * rowBytes];
                raf.seek(offset);
                raf.readFully(buf);

                ByteBuffer bb = ByteBuffer.wrap(buf).order(byteOrder);
                for (int r = 0; r < rowsInStrip; r++) {
                    int rowBase = r * rowBytes;
                    for (int x = 0; x < width; x++) {
                        int pixelOffset = rowBase + x * raw.samplesPerPixel * bytesPerSample; // Band 0
                        values[row + r][x] = readSample(bb, pixelOffset, raw.bitsPerSample, raw.sampleFormat);
                    }
                }
                row += rowsInStrip;
            }
        }
        return values;
    }

    private static float readSample(ByteBuffer bb, int byteOffset, int bitsPerSample, int sampleFormat) {
        switch (bitsPerSample) {
            case 32:
                if (sampleFormat == SAMPLE_FORMAT_IEEE_FLOAT) {
                    return bb.getFloat(byteOffset);
                } else if (sampleFormat == SAMPLE_FORMAT_SIGNED_INT) {
                    return bb.getInt(byteOffset);
                } else {
                    return (float) (bb.getInt(byteOffset) & 0xFFFFFFFFL); // unsigned 32
                }
            case 16:
                if (sampleFormat == SAMPLE_FORMAT_SIGNED_INT) {
                    return bb.getShort(byteOffset);
                } else {
                    return bb.getShort(byteOffset) & 0xFFFF; // unsigned 16
                }
            case 8:
                return bb.get(byteOffset) & 0xFF;
            default:
                throw new IllegalStateException("Nicht unterstützte BitsPerSample: " + bitsPerSample);
        }
    }

    /** Liest die ersten 2 Bytes des TIFF-Headers ("II" = Little, "MM" = Big Endian). */
    private static ByteOrder detectByteOrder(File file) throws IOException {
        try (RandomAccessFile raf = new RandomAccessFile(file, "r")) {
            byte[] header = new byte[2];
            raf.readFully(header);
            if (header[0] == 'I' && header[1] == 'I') {
                return ByteOrder.LITTLE_ENDIAN;
            }
            if (header[0] == 'M' && header[1] == 'M') {
                return ByteOrder.BIG_ENDIAN;
            }
            throw new IOException("Kein gültiger TIFF-Header (weder 'II' noch 'MM'): " + file);
        }
    }

    /**
     * Extrahiert Band 0 aus einem via {@code ImageReader.read()} gelieferten
     * Raster (Fallback-Pfad für komprimierte/planare TIFFs).
     */
    private static float[][] extractHeightBand(Raster raster, int width, int height, int numBands) {
        if (numBands < 1) {
            throw new IllegalStateException("TIFF hat keine Bänder - unerwartetes Format");
        }
        float[][] values = new float[height][width];
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                values[y][x] = raster.getSampleFloat(x, y, 0);
            }
        }
        return values;
    }

    // ------------------------------------------------------------------
    // Metadaten-Parsing
    // ------------------------------------------------------------------

    private static IIOMetadata safeReadMetadata(ImageReader reader) {
        try {
            return reader.getImageMetadata(0);
        } catch (IOException e) {
            return null;
        }
    }

    private static IIOMetadataNode findIfd(IIOMetadata metadata) {
        if (metadata == null) {
            return null;
        }
        try {
            IIOMetadataNode root = (IIOMetadataNode) metadata.getAsTree("javax_imageio_tiff_image_1.0");
            return (IIOMetadataNode) root.getElementsByTagName("TIFFIFD").item(0);
        } catch (Exception e) {
            return null;
        }
    }

    /** Best-effort Extraktion der GeoTIFF-Georeferenzierungs-Tags. */
    private static GeoTags parseGeoTags(IIOMetadata metadata) {
        GeoTags tags = new GeoTags();
        IIOMetadataNode ifd = findIfd(metadata);
        if (ifd == null) {
            return tags;
        }
        try {
            org.w3c.dom.NodeList fields = ifd.getElementsByTagName("TIFFField");
            for (int i = 0; i < fields.getLength(); i++) {
                IIOMetadataNode field = (IIOMetadataNode) fields.item(i);
                int tagNumber = Integer.parseInt(field.getAttribute("number"));

                if (tagNumber == TAG_MODEL_PIXEL_SCALE) {
                    double[] scale = readDoubleArray(field);
                    if (scale.length >= 2) {
                        tags.pixelSizeX = scale[0];
                        tags.pixelSizeY = scale[1];
                    }
                } else if (tagNumber == TAG_MODEL_TIEPOINT) {
                    double[] tiepoint = readDoubleArray(field);
                    if (tiepoint.length >= 5) {
                        tags.originX = tiepoint[3];
                        tags.originY = tiepoint[4];
                    }
                } else if (tagNumber == TAG_GDAL_NODATA) {
                    String s = readAsciiValue(field);
                    if (s != null) {
                        try {
                            tags.noDataValue = Float.parseFloat(s.trim());
                        } catch (NumberFormatException ignored) {
                            // kein gültiger NoData-Wert - ignorieren
                        }
                    }
                }
            }
        } catch (Exception e) {
            // Best-effort: fehlerhafte/fehlende Tags dürfen den Read nicht abbrechen
        }
        return tags;
    }

    /** Liest die für den direkten Strip-Zugriff nötigen Baseline-Tags aus. */
    private static RawTiffInfo parseRawTiffInfo(IIOMetadata metadata) {
        RawTiffInfo info = new RawTiffInfo();
        IIOMetadataNode ifd = findIfd(metadata);
        if (ifd == null) {
            return info;
        }
        try {
            org.w3c.dom.NodeList fields = ifd.getElementsByTagName("TIFFField");
            for (int i = 0; i < fields.getLength(); i++) {
                IIOMetadataNode field = (IIOMetadataNode) fields.item(i);
                int tagNumber = Integer.parseInt(field.getAttribute("number"));
                long[] arr;

                switch (tagNumber) {
                    case TAG_COMPRESSION:
                        arr = readLongArray(field);
                        if (arr.length > 0) info.compression = (int) arr[0];
                        break;
                    case TAG_SAMPLES_PER_PIXEL:
                        arr = readLongArray(field);
                        if (arr.length > 0) info.samplesPerPixel = (int) arr[0];
                        break;
                    case TAG_BITS_PER_SAMPLE:
                        arr = readLongArray(field);
                        if (arr.length > 0) info.bitsPerSample = (int) arr[0];
                        break;
                    case TAG_PLANAR_CONFIGURATION:
                        arr = readLongArray(field);
                        if (arr.length > 0) info.planarConfiguration = (int) arr[0];
                        break;
                    case TAG_SAMPLE_FORMAT:
                        arr = readLongArray(field);
                        if (arr.length > 0) info.sampleFormat = (int) arr[0];
                        break;
                    case TAG_ROWS_PER_STRIP:
                        arr = readLongArray(field);
                        if (arr.length > 0) info.rowsPerStrip = (int) arr[0];
                        break;
                    case TAG_STRIP_OFFSETS:
                        info.stripOffsets = readLongArray(field);
                        break;
                    case TAG_STRIP_BYTE_COUNTS:
                        info.stripByteCounts = readLongArray(field);
                        break;
                    default:
                        break;
                }
            }
        } catch (Exception e) {
            // Best-effort - im Zweifel greift der Fallback-Pfad (canUseDirectStripRead() == false)
        }
        return info;
    }

    private static double[] readDoubleArray(IIOMetadataNode field) {
        org.w3c.dom.NodeList doubles = field.getElementsByTagName("TIFFDouble");
        double[] result = new double[doubles.getLength()];
        for (int i = 0; i < doubles.getLength(); i++) {
            IIOMetadataNode n = (IIOMetadataNode) doubles.item(i);
            result[i] = Double.parseDouble(n.getAttribute("value"));
        }
        return result;
    }

    /** Generisch: liest alle Nachfahren-Elemente mit "value"-Attribut als long (deckt TIFFShort/TIFFLong ab). */
    private static long[] readLongArray(IIOMetadataNode field) {
        List<Long> result = new ArrayList<Long>();
        org.w3c.dom.NodeList all = field.getElementsByTagName("*");
        for (int i = 0; i < all.getLength(); i++) {
            org.w3c.dom.Node n = all.item(i);
            if (n instanceof IIOMetadataNode) {
                IIOMetadataNode e = (IIOMetadataNode) n;
                if (e.hasAttribute("value")) {
                    try {
                        result.add(Long.parseLong(e.getAttribute("value")));
                    } catch (NumberFormatException ignored) {
                        // keine numerische value - z.B. TIFFAscii, ignorieren
                    }
                }
            }
        }
        long[] arr = new long[result.size()];
        for (int i = 0; i < arr.length; i++) {
            arr[i] = result.get(i);
        }
        return arr;
    }

    private static String readAsciiValue(IIOMetadataNode field) {
        org.w3c.dom.NodeList asciis = field.getElementsByTagName("TIFFAscii");
        if (asciis.getLength() == 0) {
            return null;
        }
        IIOMetadataNode n = (IIOMetadataNode) asciis.item(0);
        return n.getAttribute("value");
    }

    /** Best-effort geparste GeoTIFF-Georeferenzierungs-Tags. */
    private static final class GeoTags {
        Double pixelSizeX;
        Double pixelSizeY;
        Double originX;
        Double originY;
        Float noDataValue;

        boolean hasGeoTransform() {
            return pixelSizeX != null && pixelSizeY != null && originX != null && originY != null;
        }
    }

    /** Baseline-TIFF-Tags, die für direkten Strip-Zugriff nötig sind. */
    private static final class RawTiffInfo {
        int compression = -1;
        int samplesPerPixel = 1;
        int bitsPerSample = -1;
        int planarConfiguration = PLANAR_CHUNKY;
        int sampleFormat = 1; // 1 = unsigned int (TIFF-Default, falls Tag fehlt)
        int rowsPerStrip = -1;
        long[] stripOffsets = new long[0];
        long[] stripByteCounts = new long[0];

        boolean canUseDirectStripRead() {
            return compression == COMPRESSION_NONE
                    && planarConfiguration == PLANAR_CHUNKY
                    && bitsPerSample > 0
                    && rowsPerStrip > 0
                    && stripOffsets.length > 0
                    && (bitsPerSample == 8 || bitsPerSample == 16 || bitsPerSample == 32);
        }

        @Override
        public String toString() {
            return "compression=" + compression
                    + ", planarConfig=" + planarConfiguration
                    + ", bitsPerSample=" + bitsPerSample
                    + ", sampleFormat=" + sampleFormat
                    + ", samplesPerPixel=" + samplesPerPixel
                    + ", rowsPerStrip=" + rowsPerStrip
                    + ", stripOffsets.length=" + stripOffsets.length
                    + ", stripByteCounts.length=" + stripByteCounts.length;
        }
    }
}
