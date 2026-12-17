package com.dan.geotiff;

import java.io.Closeable;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Eine geöffnete GeoTIFF-Datei: Aufbau, Lage, Bänder und Zellwerte.
 * <p>
 * Beim Öffnen werden nur die Verzeichnisse gelesen; Zellwerte kommen
 * ausschnittweise mit {@link #read}. Unterstützt werden TIFF und BigTIFF,
 * Streifen und Kacheln, alle Zahlentypen von 1 bis 64 Bit, mehrere Bänder und
 * die Kompressionen LZW, Deflate, PackBits, JPEG und ZSTD. Für andere
 * Verfahren siehe {@link GdalFallback}.
 * <p>
 * Neben der Datei liegende Ergänzungen von GDAL werden mitgelesen: Masken
 * ({@code .msk}) und Übersichten ({@code .ovr}).
 */
public final class GeoTiffFile implements Closeable {

    /** Übliche Endungen, ohne Punkt. */
    public static final java.util.List<String> EXTENSIONS = java.util.List.of("tif", "tiff", "gtiff", "btf", "tf8");

    private static final int T_DESCRIPTION = 270;
    private static final int T_SOFTWARE = 305;
    private static final int T_DATETIME = 306;
    private static final int T_ARTIST = 315;
    private static final int T_SUB_IFDS = 330;
    private static final int T_GDAL_METADATA = 42112;
    private static final int T_GDAL_NODATA = 42113;

    private static final int REDUCED = 1;
    private static final int MASK = 4;

    private final TiffSource src;
    private final List<TiffSource> sidecars = new ArrayList<>();
    private final TiffImage main;
    /** Alle Stufen: zuerst das Hauptbild, dann die Übersichten, von fein nach grob. */
    private final List<TiffImage> levels = new ArrayList<>();
    private final List<TiffImage> masks = new ArrayList<>();
    private GeoReference geo;
    private GdalMetadata metadata;
    private Double noData;
    private final int pages;
    private boolean externalMask;
    private boolean externalOverviews;
    /** Von GDAL umgewandelte Fassung, wenn die Kompression nicht eingebaut ist; entsteht beim ersten Lesen. */
    private GeoTiffFile converted;

    private GeoTiffFile(TiffSource src) throws IOException {
        this.src = src;
        List<TiffImage> found = new ArrayList<>();
        int count = scan(src, found, masks);
        if (found.isEmpty()) {
            throw new GeoTiffException("Die Datei enthält kein Bild: " + src.path().getFileName());
        }
        main = found.get(0);
        levels.addAll(found);
        pages = count;
        geo = GeoReference.read(main.ifd);
        metadata = GdalMetadata.parse(main.ifd.text(T_GDAL_METADATA));
        noData = parseNoData(main.ifd.text(T_GDAL_NODATA));
    }

    /**
     * Öffnet eine Datei.
     *
     * @throws GeoTiffException mit dem Grund, wenn die Datei kein lesbares TIFF ist
     */
    public static GeoTiffFile open(Path path) throws IOException {
        TiffSource src = TiffSource.open(path);
        try {
            GeoTiffFile f = new GeoTiffFile(src);
            f.openSidecars();
            return f;
        } catch (IOException | RuntimeException ex) {
            src.close();
            if (ex instanceof IndexOutOfBoundsException || ex instanceof IllegalArgumentException || ex instanceof ArithmeticException) {
                throw new GeoTiffException("Die Datei ist beschädigt: " + path.getFileName(), ex);
            }
            throw ex;
        }
    }

    /** Sammelt das erste Bild, seine Übersichten und Masken; liefert die Zahl der eigenständigen Bilder. */
    private static int scan(TiffSource src, List<TiffImage> images, List<TiffImage> masks) throws IOException {
        Set<Long> seen = new HashSet<>();
        int full = 0;
        long at = src.firstIfd();
        while (at != 0 && seen.add(at)) {
            Ifd ifd;
            try {
                ifd = Ifd.read(src, at);
            } catch (GeoTiffException ex) {
                if (full > 0) {
                    break; // Das Hauptbild ist da; ein kaputtes Folgeverzeichnis soll es nicht verhindern
                }
                throw ex;
            }
            long kind = ifd.first(TiffImage.T_SUBFILE, 0);
            if ((kind & MASK) != 0) {
                if (full <= 1) {
                    masks.add(TiffImage.of(src, ifd));
                }
            } else if ((kind & REDUCED) != 0) {
                if (full == 1) {
                    images.add(TiffImage.of(src, ifd));
                }
            } else {
                full++;
                if (full == 1) {
                    images.add(TiffImage.of(src, ifd));
                    for (long sub : ifd.longs(T_SUB_IFDS)) {
                        if (sub != 0 && seen.add(sub)) {
                            Ifd s = Ifd.read(src, sub);
                            if ((s.first(TiffImage.T_SUBFILE, 0) & REDUCED) != 0) {
                                images.add(TiffImage.of(src, s));
                            }
                        }
                    }
                }
            }
            at = ifd.next();
        }
        return full;
    }

    private void openSidecars() throws IOException {
        Path file = src.path();
        Sidecar pam = Sidecar.pam(file);
        if (pam != null) {
            metadata = metadata.overlaidBy(pam.metadata);
            Double v = parseNoData(pam.metadata.getNoData());
            noData = v != null ? v : noData;
        }
        geo = geo.with(pam, geo.hasTransform() ? null : Sidecar.world(file), geo.getCrs() != null ? null : Sidecar.projection(file));
        Path msk = file.resolveSibling(file.getFileName() + ".msk");
        if (masks.isEmpty() && Files.isRegularFile(msk)) {
            TiffSource s = TiffSource.open(msk);
            sidecars.add(s);
            List<TiffImage> found = new ArrayList<>();
            scan(s, found, found);
            masks.addAll(found);
            externalMask = !found.isEmpty();
        }
        Path ovr = file.resolveSibling(file.getFileName() + ".ovr");
        if (levels.size() == 1 && Files.isRegularFile(ovr)) {
            TiffSource s = TiffSource.open(ovr);
            sidecars.add(s);
            long at = s.firstIfd();
            Set<Long> seen = new HashSet<>();
            while (at != 0 && seen.add(at)) {
                Ifd ifd = Ifd.read(s, at);
                TiffImage im = TiffImage.of(s, ifd);
                ((ifd.first(TiffImage.T_SUBFILE, 0) & MASK) != 0 ? masks : levels).add(im);
                at = ifd.next();
            }
            externalOverviews = levels.size() > 1;
        }
    }

    static Double parseNoData(String text) {
        if (text == null || text.isBlank()) {
            return null;
        }
        String s = text.trim().toLowerCase(java.util.Locale.ROOT);
        if (s.contains("nan")) {
            return Double.NaN;
        }
        if (s.startsWith("inf") || s.startsWith("+inf")) {
            return Double.POSITIVE_INFINITY;
        }
        if (s.startsWith("-inf")) {
            return Double.NEGATIVE_INFINITY;
        }
        try {
            return Double.valueOf(s);
        } catch (NumberFormatException ex) {
            return null;
        }
    }

    // ------------------------------------------------------------------ Aufbau

    public Path getPath() { return src.path(); }
    public long getFileSize() { return src.length(); }
    public boolean isBigTiff() { return src.isBigTiff(); }
    public boolean isLittleEndian() { return src.order() == java.nio.ByteOrder.LITTLE_ENDIAN; }
    public int getWidth() { return main.width; }
    public int getHeight() { return main.height; }
    public int getBandCount() { return main.bands; }
    public CellType getCellType() { return main.type; }
    public boolean isTiled() { return main.tiled; }
    public int getBlockWidth() { return main.blockWidth; }
    public int getBlockHeight() { return main.blockHeight; }
    /** {@code true}: Jedes Band liegt für sich; sonst stehen die Bänder je Zelle hintereinander. */
    public boolean isBandSeparate() { return main.separate; }
    public String getCompression() { return Codecs.name(main.compression); }
    public boolean isCompressed() { return main.compression != Codecs.NONE; }
    /** 1 = ohne, 2 = Differenzen, 3 = Differenzen für Kommazahlen. */
    public int getPredictor() { return main.compression == Codecs.NONE ? 1 : main.predictor; }
    /** {@code false}: Die Kompression ist nicht eingebaut; gelesen wird über {@link GdalFallback}, falls GDAL da ist. */
    public boolean isBuiltIn() {
        return Codecs.isBuiltIn(main.compression) && (main.compression != Codecs.JPEG || main.type.bits() == 8);
    }
    /** Größe der gespeicherten Zellwerte des Hauptbildes. */
    public long getStoredBytes() { return main.storedBytes(); }
    /** Zahl der eigenständigen Bilder in der Datei; gelesen wird immer das erste. */
    public int getPageCount() { return pages; }
    public GeoReference getGeoReference() { return geo; }
    public GdalMetadata getMetadata() { return metadata; }

    /** Der in der Datei genannte Wert für „keine Daten“ oder {@code null}. */
    public Double getNoData() { return noData; }
    public boolean hasMask() { return !masks.isEmpty(); }
    public boolean isMaskExternal() { return externalMask; }
    public boolean isOverviewExternal() { return externalOverviews; }

    /** Stufen einschließlich des Hauptbildes (Stufe 0). */
    public int getLevelCount() { return isBuiltIn() ? levels.size() : 1; }
    public int getWidth(int level) { return levels.get(level).width; }
    public int getHeight(int level) { return levels.get(level).height; }

    /** Farbtabelle (0xRRGGBB je Wert) oder {@code null}. */
    public int[] getColorTable() throws IOException {
        int[] own = main.colorTable();
        return own != null || main.bands != 1 || !main.type.isInteger() ? own : metadata.getColourTable();
    }

    /** {@code true}: Laut Datei sind die ersten drei Bänder Rot, Grün und Blau. */
    public boolean isColourImage() {
        return main.bands >= 3 && (main.photometric == TiffImage.PHOTO_RGB || main.photometric == TiffImage.PHOTO_YCBCR);
    }

    /** {@code true}: Der Wert 0 steht für Weiß, der größte für Schwarz. */
    public boolean isWhiteZero() { return main.photometric == TiffImage.PHOTO_WHITE_ZERO; }

    /** Bedeutung eines Bandes, etwa „Rot“ oder „Alpha“; sonst leer. Bänder zählen ab 0. */
    public String getBandMeaning(int band) {
        if (isColourImage() && band < 3) {
            return new String[] {"Rot", "Grün", "Blau"}[band];
        }
        if (main.photometric == TiffImage.PHOTO_PALETTE && band == 0) {
            return "Farbtabelle";
        }
        int extra = band - (main.bands - main.extraSamples.length);
        if (extra >= 0 && extra < main.extraSamples.length && main.extraSamples[extra] != 0) {
            return "Alpha";
        }
        return "";
    }

    /** Beschreibende Textfelder der Datei (Software, Datum …) in fester Reihenfolge, nur vorhandene. */
    public Map<String, String> getTextFields() throws IOException {
        Map<String, String> out = new LinkedHashMap<>();
        put(out, "Beschreibung", main.ifd.text(T_DESCRIPTION));
        put(out, "Erstellt mit", main.ifd.text(T_SOFTWARE));
        put(out, "Erstellt am", main.ifd.text(T_DATETIME));
        put(out, "Urheber", main.ifd.text(T_ARTIST));
        return out;
    }

    private static void put(Map<String, String> map, String key, String value) {
        if (value != null && !value.isBlank()) {
            map.put(key, value.trim());
        }
    }

    // ------------------------------------------------------------------ Zellwerte

    /**
     * Günstige Zeilenzahl, um ein Raster von oben nach unten durchzulesen:
     * ganze Datenblöcke, damit keiner zweimal entpackt wird, aber nicht mehr
     * als nötig auf einmal im Speicher.
     */
    public int rowsPerPass(int level) {
        TiffImage im = levels.get(level);
        int few = Math.max(1, (4 << 20) / im.width);
        int rows = im.compression == Codecs.NONE && !im.tiled ? few : (few + im.blockHeight - 1) / im.blockHeight * im.blockHeight;
        return Math.max(1, Math.min(Math.min(rows, im.height), (Integer.MAX_VALUE - 16) / im.width));
    }

    /** Liest das ganze Band des Hauptbildes; Zellen ohne Daten sind {@code NaN}. */
    public double[] readBand(int band) throws IOException {
        double[] out = new double[Math.multiplyExact(main.width, main.height)];
        read(0, band, 0, 0, main.width, main.height, out);
        return out;
    }

    /** Wie {@link #read(int, int, int, int, int, int, float[])} mit doppelter Genauigkeit. */
    public void read(int level, int band, int x, int y, int w, int h, double[] out) throws IOException {
        require(out.length, w, h);
        cells(level, band, x, y, w, h, (cx, cy, v, n) -> System.arraycopy(v, 0, out, cy * w + cx, n));
    }

    /**
     * Liest einen Ausschnitt. Zellen ohne Daten (NoData-Wert oder Maske) sind
     * {@code NaN}; Skalierung und Versatz aus den Metadaten sind nicht
     * angewandt.
     *
     * @param level Stufe: 0 = volle Auflösung, darüber die Übersichten
     * @param band  Band, ab 0 gezählt
     * @param out   nimmt {@code w × h} Werte zeilenweise auf
     */
    public void read(int level, int band, int x, int y, int w, int h, float[] out) throws IOException {
        require(out.length, w, h);
        cells(level, band, x, y, w, h, (cx, cy, v, n) -> {
            int o = cy * w + cx;
            for (int i = 0; i < n; i++) {
                out[o + i] = (float) v[i];
            }
        });
    }

    /** Nimmt Zellen entgegen, zeilenweise und aus mehreren Threads, jede Zelle genau einmal. */
    @FunctionalInterface
    public interface CellRow {
        /**
         * @param x      Spalte und Zeile der ersten Zelle, gezählt im gelesenen Ausschnitt
         * @param values die Werte, {@code NaN} = keine Daten; das Feld gehört dem Leser und gilt nur während des Aufrufs
         */
        void accept(int x, int y, double[] values, int count);
    }

    /**
     * Reicht einen Ausschnitt zeilenweise durch, ohne ihn im Speicher zu sammeln; verteilt auf alle Kerne.
     *
     * @param level Stufe: 0 = volle Auflösung, darüber die Übersichten
     */
    public void scan(int level, int band, int x, int y, int w, int h, CellRow sink) throws IOException {
        cells(level, band, x, y, w, h, sink::accept);
    }

    /**
     * Liest die Kreuzungen der angegebenen Spalten und Zeilen (beide aufsteigend). Entpackt werden nur die Datenblöcke,
     * in denen eine dieser Zellen liegt.
     *
     * @param out nimmt {@code cols.length × rows.length} Werte zeilenweise auf; {@code NaN} = keine Daten
     */
    public void sample(int level, int band, int[] cols, int[] rows, float[] out) throws IOException {
        require(out.length, cols.length, rows.length);
        TiffImage im = levels.get(level);
        if (!isBuiltIn()) {
            converted().sample(0, band, cols, rows, out);
            return;
        }
        Double nd = applicable(noData, im.type);
        boolean single = im.type.kind() == CellType.Kind.FLOAT && im.type.bits() <= 32;
        int n = cols.length;
        try {
            im.sample(band, cols, rows, nd != null ? nd : 0, (first, r, v, count) -> {
                blank(v, count, nd, single);
                for (int i = 0; i < count; i++) {
                    out[r * n + first + i] = (float) v[i];
                }
            });
            TiffImage mask = maskFor(im);
            if (mask != null) {
                mask.sample(Math.min(band, mask.bands - 1), cols, rows, 0, (first, r, v, count) -> {
                    for (int i = 0; i < count; i++) {
                        if (v[i] == 0) {
                            out[r * n + first + i] = Float.NaN;
                        }
                    }
                });
            }
        } catch (IndexOutOfBoundsException ex) {
            throw new GeoTiffException("Ein Datenblock ist beschädigt", ex);
        }
    }

    /** Zellen, die für eine solche Stichprobe zu entpacken wären; Maß für ihre Dauer. */
    public long sampleCost(int level, int[] cols, int[] rows) {
        return levels.get(level).sampleCost(cols, rows);
    }

    /** Breite und Höhe der Datenblöcke einer Stufe. */
    public int[] getBlockSize(int level) {
        return new int[] {levels.get(level).blockWidth, levels.get(level).blockHeight};
    }

    private static void require(int length, int w, int h) {
        if (length < (long) w * h) {
            throw new IllegalArgumentException("Zielfeld zu klein: " + length + " statt " + (long) w * h);
        }
    }

    private synchronized GeoTiffFile converted() throws IOException {
        if (converted == null) {
            Path file = GdalFallback.convert(src.path(), getCompression());
            try {
                converted = new GeoTiffFile(TiffSource.open(file));
            } finally {
                if (converted == null) {
                    GdalFallback.discard(file);
                }
            }
        }
        return converted;
    }

    private void cells(int level, int band, int x, int y, int w, int h, TiffImage.RowSink sink) throws IOException {
        TiffImage im = levels.get(level);
        if (band < 0 || band >= im.bands || x < 0 || y < 0 || w <= 0 || h <= 0 || x > im.width - w || y > im.height - h) {
            throw new IllegalArgumentException("Ausschnitt außerhalb des Rasters");
        }
        if (!isBuiltIn()) {
            converted().cells(0, band, x, y, w, h, sink);
            return;
        }
        boolean[] hidden = hidden(im, band, x, y, w, h);
        Double nd = applicable(noData, im.type);
        boolean single = im.type.kind() == CellType.Kind.FLOAT && im.type.bits() <= 32;
        double fill = nd != null ? nd : 0;
        try {
            im.read(band, x, y, w, h, fill, (cx, cy, v, n) -> {
                blank(v, n, nd, single);
                if (hidden != null) {
                    int o = cy * w + cx;
                    for (int i = 0; i < n; i++) {
                        if (hidden[o + i]) {
                            v[i] = Double.NaN;
                        }
                    }
                }
                sink.put(cx, cy, v, n);
            });
        } catch (IndexOutOfBoundsException ex) {
            throw new GeoTiffException("Ein Datenblock ist beschädigt", ex);
        }
    }

    /** Ersetzt den NoData-Wert durch {@code NaN}. */
    private static void blank(double[] v, int n, Double nd, boolean single) {
        if (nd != null && !nd.isNaN()) {
            double d = nd;
            float f = (float) d;
            for (int i = 0; i < n; i++) {
                if (v[i] == d || single && near((float) v[i], f)) {
                    v[i] = Double.NaN;
                }
            }
        }
    }

    private TiffImage maskFor(TiffImage im) {
        for (TiffImage m : masks) {
            if (m.width == im.width && m.height == im.height) {
                return m;
            }
        }
        return null;
    }

    /** Zellen, die eine Maske ausblendet, oder {@code null} ohne passende Maske. */
    private boolean[] hidden(TiffImage im, int band, int x, int y, int w, int h) throws IOException {
        TiffImage m = maskFor(im);
        if (m == null) {
            return null;
        }
        boolean[] out = new boolean[Math.multiplyExact(w, h)];
        m.read(Math.min(band, m.bands - 1), x, y, w, h, 0, (cx, cy, v, n) -> {
            int o = cy * w + cx;
            for (int i = 0; i < n; i++) {
                out[o + i] = v[i] == 0;
            }
        });
        return out;
    }

    /** Ein NoData-Wert, den der Zahlentyp gar nicht darstellen kann, gilt nicht (etwa -9999 bei Byte). */
    private static Double applicable(Double nd, CellType type) {
        if (nd == null || type.isInteger() && (nd.isNaN() || nd != Math.rint(nd) || nd < type.min() || nd > type.max())) {
            return null;
        }
        return nd;
    }

    /** Gleichheit mit dem Spielraum, den GDAL lässt: Der Text in der Datei rundet den Wert oft. */
    private static boolean near(float a, float b) {
        return a == b || Math.abs(a - b) < Math.ulp(1f) * Math.abs(a + b) * 2;
    }

    @Override
    public synchronized void close() throws IOException {
        if (converted != null) {
            Path file = converted.getPath();
            converted.close();
            converted = null;
            GdalFallback.discard(file);
        }
        BlockCache.drop(levels::contains);
        for (TiffSource s : sidecars) {
            s.close();
        }
        src.close();
    }
}
