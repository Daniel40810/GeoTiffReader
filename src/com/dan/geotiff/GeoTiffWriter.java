package com.dan.geotiff;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.AccessDeniedException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.BooleanSupplier;
import java.util.function.DoubleConsumer;
import java.util.stream.IntStream;

import com.dan.crs.Crs;

/**
 * Schreibt ein Raster als GeoTIFF, auf Wunsch als Cloud Optimized GeoTIFF.
 * <p>
 * Die Werte kommen zeilenweise von oben nach unten aus einer {@link Source}
 * und werden sofort gepackt; im Speicher steht nie mehr als ein Streifen in
 * Höhe eines Datenblocks je Auflösungsstufe. Übersichten entstehen dabei
 * gleich mit. Erst zum Schluss, wenn alle Größen feststehen, wird die Datei
 * zusammengesetzt: Kopf, alle Verzeichnisse, dann die Daten, die kleinste
 * Übersicht zuerst. Das ist der Aufbau, den GDAL für COG festlegt
 * ({@code LAYOUT=IFDS_BEFORE_DATA}); ein gewöhnliches GeoTIFF bekommt ihn
 * ebenso, nur ohne die Kennzeichnung. BigTIFF wird es nur, wenn die Datei
 * sonst über 4 GB käme.
 * <p>
 * Geschrieben wird zuerst in eine Datei {@code .part} daneben; erst wenn alles
 * gelungen ist, ersetzt sie das Ziel. Ein Abbruch hinterlässt nichts.
 */
public final class GeoTiffWriter {

    /** Verlustfreie Kompressionen. */
    public enum Compression {
        DEFLATE("Deflate", Codecs.DEFLATE),
        LZW("LZW", Codecs.LZW),
        NONE("Ohne", Codecs.NONE);

        private final String label;
        final int code;

        Compression(String label, int code) {
            this.label = label;
            this.code = code;
        }

        @Override
        public String toString() { return label; }
    }

    /**
     * Aufbau der Datei.
     *
     * @param tile      Kantenlänge der Kacheln (Vielfaches von 16), 0 = Streifen
     * @param overviews mit verkleinerten Fassungen, bis eine in eine Kachel passt
     * @param cog       als Cloud Optimized GeoTIFF: Kacheln und Übersichten sind dann Pflicht
     * @param bigTiff   BigTIFF auch dann, wenn die Datei kleiner als 4 GB bleibt; sonst nur, wenn nötig
     */
    public record Settings(Compression compression, int tile, boolean overviews, boolean cog, boolean bigTiff) {

        public Settings(Compression compression, int tile, boolean overviews, boolean cog) {
            this(compression, tile, overviews, cog, false);
        }

        public Settings {
            if (tile < 0 || tile % 16 != 0 || cog && (tile == 0 || !overviews)) {
                throw new IllegalArgumentException("Kacheln müssen ein Vielfaches von 16 sein; ein COG braucht Kacheln und Übersichten");
            }
        }

        /** Wie GDAL ein COG anlegt: Kacheln zu 512. */
        public static Settings cog(Compression c) {
            return new Settings(c, 512, true, true);
        }
    }

    /** Was die Werte der ersten Bänder bedeuten. */
    public enum Photometric {
        GREY(1), RGB(2), PALETTE(3), WHITE_ZERO(0);

        final int code;

        Photometric(int code) { this.code = code; }
    }

    /** Woher die Werte kommen. */
    @FunctionalInterface
    public interface Source {
        /**
         * Liest ganze Zeilen eines Bandes; gefragt wird von oben nach unten.
         *
         * @param band ab 0
         * @param out  nimmt {@code rows × Breite} Werte auf; {@code NaN} = keine Daten
         */
        void read(int band, int y, int rows, double[] out) throws IOException;
    }

    private static final int T_SUBFILE = 254;
    private static final int T_WIDTH = 256;
    private static final int T_HEIGHT = 257;
    private static final int T_BITS = 258;
    private static final int T_COMPRESSION = 259;
    private static final int T_PHOTOMETRIC = 262;
    private static final int T_DESCRIPTION = 270;
    private static final int T_STRIP_OFFSETS = 273;
    private static final int T_SAMPLES = 277;
    private static final int T_ROWS_PER_STRIP = 278;
    private static final int T_STRIP_COUNTS = 279;
    private static final int T_PLANAR = 284;
    private static final int T_SOFTWARE = 305;
    private static final int T_PREDICTOR = 317;
    private static final int T_COLORMAP = 320;
    private static final int T_TILE_WIDTH = 322;
    private static final int T_TILE_HEIGHT = 323;
    private static final int T_TILE_OFFSETS = 324;
    private static final int T_TILE_COUNTS = 325;
    private static final int T_EXTRA_SAMPLES = 338;
    private static final int T_SAMPLE_FORMAT = 339;
    private static final int T_PIXEL_SCALE = 33550;
    private static final int T_TIEPOINT = 33922;
    private static final int T_TRANSFORM = 34264;
    private static final int T_GEO_KEYS = 34735;
    private static final int T_GEO_DOUBLES = 34736;
    private static final int T_GEO_ASCII = 34737;
    private static final int T_GDAL_METADATA = 42112;
    private static final int T_GDAL_NODATA = 42113;

    /** So viele Zellen holt ein Aufruf der Quelle höchstens. */
    private static final int READ_CELLS = 4 << 20;
    /** Ungefähre Größe eines Streifens, wenn ohne Kacheln geschrieben wird. */
    private static final int STRIP_BYTES = 256 << 10;
    private static final long CLASSIC_LIMIT = 0xFFFF_FFFFL;
    private static final String SOFTWARE = "GeoTIFF Studio";

    private final int width;
    private final int height;
    private final int bands;
    private final CellType type;
    private final int size;
    private final Source source;
    private double[] transform;
    private Crs crs;
    private GeoReference like;
    private Double noData;
    private boolean mask;
    private int[] colours;
    private Photometric photometric = Photometric.GREY;
    private int alpha = -1;
    private final String[] descriptions;
    private final String[] units;
    private final double[] scales;
    private final double[] offsets;
    private boolean classes;
    private String text = "";
    private String warning = "";

    /**
     * @param type Zahlentyp der Datei; siehe {@link #storable}
     */
    public GeoTiffWriter(int width, int height, int bands, CellType type, Source source) {
        if (width <= 0 || height <= 0 || bands <= 0) {
            throw new IllegalArgumentException("Ein Raster braucht mindestens eine Zelle und ein Band");
        }
        if (!storable(type).equals(type)) {
            throw new IllegalArgumentException("Zahlentyp " + type.gdalName() + " wird so nicht geschrieben");
        }
        this.width = width;
        this.height = height;
        this.bands = bands;
        this.type = type;
        this.size = type.bits() / 8;
        this.source = source;
        descriptions = new String[bands];
        units = new String[bands];
        scales = new double[bands];
        offsets = new double[bands];
        java.util.Arrays.fill(descriptions, "");
        java.util.Arrays.fill(units, "");
        java.util.Arrays.fill(scales, 1);
    }

    /**
     * Der Zahlentyp, in dem Werte dieses Typs geschrieben werden: weniger als 8 Bit als Byte, 24 Bit als 32 Bit. Die
     * Werte bleiben dabei, wie sie sind.
     *
     * @throws IllegalArgumentException für komplexe Zahlen
     */
    public static CellType storable(CellType t) {
        return switch (t.kind()) {
            case UNSIGNED -> t.bits() <= 8 ? new CellType(CellType.Kind.UNSIGNED, 8) : t.bits() <= 16 ? new CellType(CellType.Kind.UNSIGNED, 16)
                    : t.bits() <= 32 ? new CellType(CellType.Kind.UNSIGNED, 32) : t;
            case SIGNED -> t;
            case FLOAT -> t.bits() == 24 ? new CellType(CellType.Kind.FLOAT, 32) : t;
            default -> throw new IllegalArgumentException("Komplexe Zahlen werden nicht geschrieben");
        };
    }

    /** Lage: x = t[0] + Spalte·t[1] + Zeile·t[2]; y = t[3] + Spalte·t[4] + Zeile·t[5], an der Zellecke. */
    public GeoTiffWriter transform(double[] t) {
        transform = t == null ? null : t.clone();
        return this;
    }

    /**
     * Das Koordinatensystem.
     *
     * @param like die Lage einer Datei: Nennt sie dasselbe System in eigenen Schlüsseln, werden diese unverändert
     *             übernommen, samt Höhensystem und Art der Zellen; sonst {@code null}
     */
    public GeoTiffWriter crs(Crs crs, GeoReference like) {
        this.crs = crs;
        this.like = like;
        return this;
    }

    /**
     * Der Wert für „keine Daten“; {@code null}: keiner. Kommazahlen ohne Daten sind dann {@code NaN}, Ganzzahlen brauchen die Maske.
     * Bei Float16 gilt der Wert, der in den Zellen ankommt (aus -9999 wird -10000), denn GDAL vergleicht dort ohne Umrechnung.
     */
    public GeoTiffWriter noData(Double value) {
        boolean half = value != null && type.kind() == CellType.Kind.FLOAT && type.bits() == 16;
        noData = half ? Double.valueOf(Float.float16ToFloat(Float.floatToFloat16(value.floatValue()))) : value;
        return this;
    }

    /** Zellen ohne Daten als Maske vermerken, wie GDAL es tut, wenn kein Wert dafür frei ist. */
    public GeoTiffWriter mask(boolean on) {
        mask = on;
        return this;
    }

    /** Farbe je Wert (0xRRGGBB) für ein einzelnes Band aus Ganzzahlen bis 16 Bit. */
    public GeoTiffWriter colours(int[] table) {
        colours = table == null ? null : table.clone();
        if (colours != null) {
            photometric = Photometric.PALETTE;
        }
        return this;
    }

    /** @param alphaBand Band mit der Deckkraft oder -1 */
    public GeoTiffWriter photometric(Photometric p, int alphaBand) {
        photometric = p;
        alpha = alphaBand;
        return this;
    }

    /** Name, Einheit, Faktor und Versatz eines Bandes, wie GDAL sie in seinen Metadaten führt. */
    public GeoTiffWriter band(int band, String description, String unit, double scale, double offset) {
        descriptions[band] = description == null ? "" : description;
        units[band] = unit == null ? "" : unit;
        scales[band] = scale;
        offsets[band] = offset;
        return this;
    }

    /** {@code true}: Die Werte sind Klassen; Übersichten nehmen die nächste Zelle statt des Mittels. */
    public GeoTiffWriter classes(boolean on) {
        classes = on;
        return this;
    }

    /** Beschreibung der Datei (TIFF-Feld {@code ImageDescription}). */
    public GeoTiffWriter text(String description) {
        text = description == null ? "" : description;
        return this;
    }

    /** Was beim letzten Schreiben nicht ganz ging, etwa ein Koordinatensystem ohne Entsprechung in GeoTIFF; sonst leer. */
    public String getWarning() { return warning; }

    /** Größe der Zellwerte ungepackt. */
    public long rawBytes() {
        return (long) width * height * bands * size;
    }

    // ------------------------------------------------------------------ Inhalt, auch für andere Ziele (GeoRaster)

    public int getWidth() { return width; }

    public int getHeight() { return height; }

    public int getBandCount() { return bands; }

    /** Der Zahlentyp, wie er geschrieben wird. */
    public CellType getCellType() { return type; }

    /** Woher die Zeilen kommen; {@code NaN} = keine Daten. */
    public Source getSource() { return source; }

    /** Die Abbildung oder {@code null}. */
    public double[] getTransform() { return transform == null ? null : transform.clone(); }

    public Crs getCrs() { return crs; }

    public Double getNoData() { return noData; }

    /** {@code true}: Zellen ohne Daten stehen in einer Maske. */
    public boolean hasMask() { return mask; }

    /** Farbtabelle (0xRRGGBB je Wert) oder {@code null}. */
    public int[] getColours() { return colours == null ? null : colours.clone(); }

    public Photometric getPhotometric() { return photometric; }

    /** Band mit der Deckkraft oder -1. */
    public int getAlphaBand() { return alpha; }

    /** {@code true}: Die Werte sind Klassen; Übersichten nehmen die nächste Zelle. */
    public boolean isClasses() { return classes; }

    public String getDescription(int band) { return descriptions[band] == null ? "" : descriptions[band]; }

    public String getUnit(int band) { return units[band] == null ? "" : units[band]; }

    public double getScale(int band) { return scales[band]; }

    public double getOffset(int band) { return offsets[band]; }

    public String getText() { return text; }

    // ------------------------------------------------------------------ Schreiben

    /**
     * Schreibt die Datei.
     *
     * @param cancelled wird zwischendurch gefragt
     * @param progress  erhält Werte von 0 bis 1, oder {@code null}
     * @return {@code false}, wenn abgebrochen; dann bleibt alles, wie es war
     */
    public boolean write(Path target, Settings s, BooleanSupplier cancelled, DoubleConsumer progress) throws IOException {
        Path dir = target.toAbsolutePath().getParent();
        if (dir == null || !Files.isDirectory(dir)) {
            throw new GeoTiffException("Den Ordner gibt es nicht: " + dir);
        }
        Path part = dir.resolve(target.getFileName() + ".part");
        Path data;
        try {
            data = Files.createTempFile(dir, ".geotiff-studio-", ".tmp");
        } catch (AccessDeniedException ex) {
            throw new GeoTiffException("In den Ordner " + dir + " darf nicht geschrieben werden");
        }
        try (FileChannel temp = FileChannel.open(data, StandardOpenOption.WRITE, StandardOpenOption.READ)) {
            Job job = new Job(s, temp, cancelled, progress);
            if (!job.pack()) {
                return false;
            }
            job.assemble(part);
            if (cancelled.getAsBoolean()) {
                Files.deleteIfExists(part);
                return false;
            }
        } catch (IOException | RuntimeException | Error ex) {
            Files.deleteIfExists(part);
            throw ex;
        } finally {
            Files.deleteIfExists(data);
        }
        replace(part, target);
        if (progress != null) {
            progress.accept(1);
        }
        return true;
    }

    /**
     * Ersetzt das Ziel durch die fertig geschriebene Datei daneben, möglichst in einem Schritt. Geht es nicht, ist die
     * Datei daneben gelöscht und das Ziel unverändert.
     */
    public static void replace(Path part, Path target) throws IOException {
        try {
            Files.move(part, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (AtomicMoveNotSupportedException ex) {
            try {
                Files.move(part, target, StandardCopyOption.REPLACE_EXISTING);
            } catch (IOException again) {
                Files.deleteIfExists(part);
                throw locked(target, again);
            }
        } catch (IOException ex) {
            Files.deleteIfExists(part);
            throw locked(target, ex);
        }
    }

    private static GeoTiffException locked(Path target, IOException cause) {
        return new GeoTiffException("„" + target.getFileName() + "“ lässt sich nicht ersetzen, vielleicht ist die Datei noch in einem anderen Programm offen",
                cause);
    }

    /** Ein Schreibvorgang. */
    private final class Job {
        final Settings settings;
        final FileChannel temp;
        final BooleanSupplier cancelled;
        final DoubleConsumer progress;
        final List<Level> levels = new ArrayList<>();
        final boolean useMask;
        final boolean predictor;
        /** Ein Wert in Bytes für die Ränder von Kacheln, je Band. */
        final byte[] fill;
        /** Was als „keine Daten“ in die Zellen kommt, oder {@code NaN}. */
        final double empty;

        Job(Settings s, FileChannel temp, BooleanSupplier cancelled, DoubleConsumer progress) {
            settings = s;
            this.temp = temp;
            this.cancelled = cancelled;
            this.progress = progress;
            useMask = mask;
            predictor = s.compression != Compression.NONE && photometric != Photometric.PALETTE;
            empty = noData != null ? noData : type.kind() == CellType.Kind.FLOAT ? Double.NaN : 0;
            fill = new byte[bands * size];
            for (int b = 0; b < bands; b++) {
                put(fill, b * size, Double.isNaN(empty) && type.isInteger() ? 0 : empty);
            }
            int w = width;
            int h = height;
            int edge = s.tile > 0 ? s.tile : 256;
            levels.add(new Level(0, w, h));
            while (s.overviews && Math.max(w, h) > edge) {
                w = (w + 1) / 2;
                h = (h + 1) / 2;
                levels.add(new Level(levels.size(), w, h));
            }
            for (int i = 0; i + 1 < levels.size(); i++) {
                levels.get(i).smaller = levels.get(i + 1);
            }
        }

        /** Liest die Quelle einmal durch und packt alle Stufen. */
        boolean pack() throws IOException {
            Level top = levels.get(0);
            int step = Math.max(1, Math.min(top.blockHeight, READ_CELLS / width));
            double[] values = new double[step * width];
            for (int y = 0, n; y < height; y += n) {
                if (cancelled.getAsBoolean()) {
                    return false;
                }
                n = Math.min(Math.min(step, height - y), top.blockHeight - top.rows); // nie über die Blockgrenze
                for (int b = 0; b < bands; b++) {
                    source.read(b, y, n, values);
                    top.take(b, n, values);
                }
                top.advance(n);
                if (progress != null) {
                    progress.accept(0.92 * (y + n) / height);
                }
            }
            for (Level l : levels) {
                l.finish();
            }
            return !cancelled.getAsBoolean();
        }

        /** Setzt die Datei zusammen: Kopf, Verzeichnisse, Daten. */
        void assemble(Path part) throws IOException {
            boolean big = settings.bigTiff;
            Layout layout = layout(big);
            if (!big && layout.total > CLASSIC_LIMIT) {
                big = true;
                layout = layout(true);
            }
            long free = Files.getFileStore(part.getParent()).getUsableSpace();
            if (free < layout.total + (1 << 20)) {
                throw new GeoTiffException(String.format(Locale.GERMANY, "Auf dem Laufwerk fehlt Platz: nötig sind %,d MB, frei sind %,d MB",
                        layout.total >> 20, free >> 20));
            }
            ByteBuffer head = ByteBuffer.allocate((int) layout.dataStart).order(ByteOrder.LITTLE_ENDIAN);
            head.put((byte) 'I').put((byte) 'I');
            if (big) {
                head.putShort((short) 43).putShort((short) 8).putShort((short) 0).putLong(layout.ifdAt[0]);
            } else {
                head.putShort((short) 42).putInt((int) layout.ifdAt[0]);
            }
            head.put(layout.ghost);
            for (int i = 0; i < layout.ifds.size(); i++) {
                long next = i + 1 < layout.ifds.size() ? layout.ifdAt[i + 1] : 0;
                layout.ifds.get(i).write(head, 0, layout.ifdAt[i], next, big);
            }
            try (FileChannel out = FileChannel.open(part, StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING, StandardOpenOption.WRITE)) {
                head.position(0).limit(head.capacity());
                write(out, head);
                ByteBuffer buffer = ByteBuffer.allocateDirect(1 << 20).order(ByteOrder.LITTLE_ENDIAN);
                long done = 0;
                long all = layout.total - layout.dataStart;
                for (Piece p : layout.pieces) {
                    if (cancelled.getAsBoolean()) {
                        return;
                    }
                    copy(p, buffer, out);
                    done += p.count;
                    if (progress != null && all > 0) {
                        progress.accept(0.92 + 0.08 * done / all);
                    }
                }
                buffer.flip();
                write(out, buffer);
                if (out.size() != layout.total) {
                    throw new GeoTiffException("Interner Fehler: Die Datei ist " + out.size() + " statt " + layout.total + " Byte lang");
                }
                out.force(false);
            }
        }

        /** Ein Datenblock mit Vorspann und Nachspann, wie COG sie vorsieht. */
        private void copy(Piece p, ByteBuffer buffer, FileChannel out) throws IOException {
            boolean cog = settings.cog;
            if (buffer.remaining() < 8 + p.count) {
                buffer.flip();
                write(out, buffer);
                buffer.clear();
            }
            if (cog) {
                buffer.putInt((int) p.count);
            }
            if (p.count <= buffer.remaining() - 4) {
                int at = buffer.position();
                ByteBuffer slice = buffer.duplicate();
                slice.limit(at + (int) p.count);
                read(temp, slice, p.from);
                buffer.position(at + (int) p.count);
                if (cog) {
                    buffer.putInt(buffer.getInt(at + (int) p.count - 4));
                }
            } else {
                buffer.flip();
                write(out, buffer);
                buffer.clear();
                long sent = 0;
                while (sent < p.count) {
                    sent += temp.transferTo(p.from + sent, p.count - sent, out);
                }
                if (cog) {
                    ByteBuffer last = ByteBuffer.allocate(4);
                    read(temp, last, p.from + p.count - 4);
                    last.flip();
                    write(out, last);
                }
            }
        }

        private Layout layout(boolean big) {
            List<IfdWriter> ifds = new ArrayList<>();
            List<long[]> imageOffsets = new ArrayList<>();
            List<long[]> maskOffsets = new ArrayList<>();
            for (Level l : levels) {
                long[] o = new long[l.counts.length];
                imageOffsets.add(o);
                ifds.add(l.ifd(false, o));
            }
            if (useMask) {
                // Wie GDAL: die Maske des Hauptbildes gleich dahinter, die der Übersichten am Ende
                for (int i = 0; i < levels.size(); i++) {
                    long[] o = new long[levels.get(i).counts.length];
                    maskOffsets.add(o);
                    ifds.add(i == 0 ? 1 : ifds.size(), levels.get(i).ifd(true, o));
                }
            }
            byte[] ghost = settings.cog ? ghost() : new byte[0];
            long at = (big ? 16 : 8) + ghost.length;
            at += at & 1;
            long[] ifdAt = new long[ifds.size()];
            for (int i = 0; i < ifds.size(); i++) {
                ifdAt[i] = at;
                at += ifds.get(i).size(big);
            }
            long dataStart = at;
            int leader = settings.cog ? 4 : 0;
            List<Piece> pieces = new ArrayList<>();
            for (int i = levels.size() - 1; i >= 0; i--) {
                Level l = levels.get(i);
                for (int k = 0; k < l.counts.length; k++) {
                    at += leader;
                    imageOffsets.get(i)[k] = at;
                    pieces.add(new Piece(l.offsets[k], l.counts[k]));
                    at += l.counts[k] + leader;
                    if (useMask) {
                        at += leader;
                        maskOffsets.get(i)[k] = at;
                        pieces.add(new Piece(l.maskOffsets[k], l.maskCounts[k]));
                        at += l.maskCounts[k] + leader;
                    }
                }
            }
            byte[] padded = new byte[(int) (ifdAt[0] - (big ? 16 : 8))];
            System.arraycopy(ghost, 0, padded, 0, ghost.length);
            return new Layout(ifds, ifdAt, padded, dataStart, at, pieces);
        }

        /** Der Text, an dem Leser ein COG erkennen, genau wie GDAL ihn schreibt. */
        private byte[] ghost() {
            String body = "LAYOUT=IFDS_BEFORE_DATA\nBLOCK_ORDER=ROW_MAJOR\nBLOCK_LEADER=SIZE_AS_UINT4\nBLOCK_TRAILER=LAST_4_BYTES_REPEATED\n"
                    + "KNOWN_INCOMPATIBLE_EDITION=NO\n " + (useMask ? "MASK_INTERLEAVED_WITH_IMAGERY=YES\n" : "");
            String head = String.format(Locale.ROOT, "GDAL_STRUCTURAL_METADATA_SIZE=%06d bytes\n", body.length());
            return (head + body).getBytes(StandardCharsets.US_ASCII);
        }

        /** Eine Auflösungsstufe: Streifen sammeln, in Blöcke schneiden, packen, die nächste Stufe füttern. */
        private final class Level {
            final int index;
            final int w;
            final int h;
            final int blockWidth;
            final int blockHeight;
            final int across;
            final int down;
            final byte[] strip;
            final byte[] valid;
            final long[] offsets;
            final long[] counts;
            final long[] maskOffsets;
            final long[] maskCounts;
            /** Zeilen im Streifen. */
            int rows;
            int blockRow;
            Level smaller;

            Level(int index, int w, int h) {
                this.index = index;
                this.w = w;
                this.h = h;
                if (settings.tile > 0) {
                    blockWidth = settings.tile;
                    blockHeight = settings.tile;
                } else {
                    blockWidth = w;
                    int even = Math.max(2, STRIP_BYTES / Math.max(1, w * bands * size) / 2 * 2);
                    blockHeight = Math.min(h, even);
                }
                across = (w + blockWidth - 1) / blockWidth;
                down = (h + blockHeight - 1) / blockHeight;
                strip = new byte[Math.multiplyExact(Math.multiplyExact(blockHeight, w), bands * size)];
                valid = useMask ? new byte[blockHeight * w] : null;
                offsets = new long[across * down];
                counts = new long[across * down];
                maskOffsets = useMask ? new long[across * down] : null;
                maskCounts = useMask ? new long[across * down] : null;
            }

            /** Nimmt {@code n} Zeilen eines Bandes ab der aktuellen Zeile des Streifens; erst {@link #advance} zählt sie. */
            void take(int band, int n, double[] v) {
                IntStream.range(0, n).parallel().forEach(r -> {
                    int row = rows + r;
                    for (int c = 0; c < w; c++) {
                        double x = v[r * w + c];
                        boolean ok = x == x;
                        int cell = row * w + c;
                        if (!ok) {
                            if (type.isInteger() && (Double.isNaN(empty) || !useMask && noData == null)) {
                                throw new IllegalStateException("Zellen ohne Daten, aber weder ein Wert dafür noch eine Maske");
                            }
                            x = empty;
                        }
                        put(strip, (cell * bands + band) * size, x);
                        if (useMask) {
                            if (band == 0) {
                                valid[cell] = (byte) (ok ? 1 : 0);
                            } else if (ok) {
                                valid[cell] = 1;
                            }
                        }
                    }
                });
            }

            void advance(int n) throws IOException {
                rows += n;
                if (rows == blockHeight) {
                    flush();
                }
            }

            void finish() throws IOException {
                if (rows > 0) {
                    flush();
                }
            }

            /** Packt die Blöcke des Streifens und gibt ihn verkleinert an die nächste Stufe weiter. */
            private void flush() throws IOException {
                byte[][] packed = new byte[across][];
                byte[][] masks = new byte[across][];
                IntStream.range(0, across).parallel().forEach(tx -> {
                    packed[tx] = block(tx);
                    if (useMask) {
                        masks[tx] = maskBlock(tx);
                    }
                });
                for (int tx = 0; tx < across; tx++) {
                    int k = blockRow * across + tx;
                    offsets[k] = append(packed[tx]);
                    counts[k] = packed[tx].length;
                    if (useMask) {
                        maskOffsets[k] = append(masks[tx]);
                        maskCounts[k] = masks[tx].length;
                    }
                }
                if (smaller != null) {
                    smaller.shrink(this);
                }
                rows = 0;
                blockRow++;
            }

            private byte[] block(int tx) {
                int x0 = tx * blockWidth;
                int cols = Math.min(blockWidth, w - x0);
                int lines = settings.tile > 0 ? blockHeight : rows;
                int rowBytes = blockWidth * bands * size;
                byte[] raw = new byte[lines * rowBytes];
                for (int r = 0; r < lines; r++) {
                    int at = r * rowBytes;
                    if (r < rows) {
                        System.arraycopy(strip, (r * w + x0) * bands * size, raw, at, cols * bands * size);
                    }
                    for (int c = r < rows ? cols : 0; c < blockWidth; c++) {
                        System.arraycopy(fill, 0, raw, at + c * bands * size, fill.length);
                    }
                }
                if (predictor) {
                    if (type.kind() == CellType.Kind.FLOAT) {
                        Codecs.applyFloat(raw, lines, rowBytes, bands, type.bits());
                    } else {
                        Codecs.applyHorizontal(raw, lines, rowBytes, bands, type.bits());
                    }
                }
                return Codecs.encode(settings.compression.code, raw, raw.length);
            }

            private byte[] maskBlock(int tx) {
                int x0 = tx * blockWidth;
                int cols = Math.min(blockWidth, w - x0);
                int lines = settings.tile > 0 ? blockHeight : rows;
                int rowBytes = (blockWidth + 7) / 8;
                byte[] raw = new byte[lines * rowBytes];
                for (int r = 0; r < Math.min(lines, rows); r++) {
                    for (int c = 0; c < cols; c++) {
                        if (valid[r * w + x0 + c] != 0) {
                            raw[r * rowBytes + (c >> 3)] |= (byte) (0x80 >> (c & 7));
                        }
                    }
                }
                return Codecs.encode(settings.compression.code, raw, raw.length);
            }

            /** Verkleinert den Streifen der größeren Stufe auf die Hälfte und hängt ihn an den eigenen. */
            void shrink(Level from) throws IOException {
                int n = (from.rows + 1) / 2;
                int start = 0;
                while (start < n) {
                    int take = Math.min(n - start, blockHeight - rows);
                    int first = start;
                    IntStream.range(0, take).parallel().forEach(j -> reduceRow(from, first + j, rows + j));
                    rows += take;
                    start += take;
                    if (rows == blockHeight) {
                        flush();
                    }
                }
            }

            private void reduceRow(Level from, int j, int row) {
                int r0 = 2 * j;
                int r1 = Math.min(2 * j + 1, from.rows - 1);
                for (int c = 0; c < w; c++) {
                    int c0 = 2 * c;
                    int c1 = Math.min(2 * c + 1, from.w - 1);
                    int cell = row * w + c;
                    boolean any = false;
                    for (int b = 0; b < bands; b++) {
                        double v;
                        if (classes) {
                            // Die nächste Zelle zur Mitte, wie GDAL mit NEAREST
                            int src = r1 * from.w + c1;
                            v = from.ok(src, b) ? from.get(src, b) : Double.NaN;
                        } else {
                            double sum = 0;
                            int count = 0;
                            for (int src : new int[] {r0 * from.w + c0, r0 * from.w + c1, r1 * from.w + c0, r1 * from.w + c1}) {
                                if (from.ok(src, b)) {
                                    sum += from.get(src, b);
                                    count++;
                                }
                            }
                            // Doppelte Zellen am Rand zählen doppelt; das Mittel bleibt dasselbe
                            v = count == 0 ? Double.NaN : type.isInteger() ? Math.floor(sum / count + 0.5) : sum / count;
                        }
                        boolean ok = v == v;
                        any |= ok;
                        put(strip, (cell * bands + b) * size, ok ? v : empty);
                    }
                    if (useMask) {
                        valid[cell] = (byte) (any ? 1 : 0);
                    }
                }
            }

            /** {@code true}: Die Zelle hat Daten. */
            boolean ok(int cell, int band) {
                if (useMask) {
                    return valid[cell] != 0;
                }
                double v = get(cell, band);
                return v == v && (noData == null || v != noData);
            }

            double get(int cell, int band) {
                return GeoTiffWriter.this.get(strip, (cell * bands + band) * size);
            }

            /** Das Verzeichnis dieser Stufe oder ihrer Maske. */
            IfdWriter ifd(boolean isMask, long[] blockOffsets) {
                IfdWriter d = new IfdWriter();
                if (index > 0 || isMask) {
                    d.longs(T_SUBFILE, (index > 0 ? 1 : 0) | (isMask ? 4 : 0));
                }
                d.longs(T_WIDTH, w);
                d.longs(T_HEIGHT, h);
                int spp = isMask ? 1 : bands;
                int[] bits = new int[spp];
                java.util.Arrays.fill(bits, isMask ? 1 : type.bits());
                d.shorts(T_BITS, bits);
                d.shorts(T_COMPRESSION, settings.compression.code);
                d.shorts(T_PHOTOMETRIC, isMask ? 4 : photometric.code);
                if (index == 0 && !isMask && !text.isBlank()) {
                    d.text(T_DESCRIPTION, text);
                }
                d.shorts(T_SAMPLES, spp);
                d.shorts(T_PLANAR, 1);
                if (settings.tile > 0) {
                    d.shorts(T_TILE_WIDTH, blockWidth);
                    d.shorts(T_TILE_HEIGHT, blockHeight);
                    d.offsets(T_TILE_OFFSETS, blockOffsets);
                    d.longs(T_TILE_COUNTS, isMask ? maskCounts : counts);
                } else {
                    d.longs(T_ROWS_PER_STRIP, blockHeight);
                    d.offsets(T_STRIP_OFFSETS, blockOffsets);
                    d.longs(T_STRIP_COUNTS, isMask ? maskCounts : counts);
                }
                if (isMask) {
                    return d;
                }
                if (index == 0) {
                    d.text(T_SOFTWARE, SOFTWARE);
                }
                if (predictor) {
                    d.shorts(T_PREDICTOR, type.kind() == CellType.Kind.FLOAT ? 3 : 2);
                }
                if (colours != null) {
                    d.shorts(T_COLORMAP, colourMap());
                }
                int base = switch (photometric) {
                    case RGB -> 3;
                    default -> 1;
                };
                if (bands > base) {
                    int[] extra = new int[bands - base];
                    if (alpha >= base) {
                        extra[alpha - base] = 2;
                    }
                    d.shorts(T_EXTRA_SAMPLES, extra);
                }
                int[] format = new int[bands];
                java.util.Arrays.fill(format, switch (type.kind()) {
                    case SIGNED -> 2;
                    case FLOAT -> 3;
                    default -> 1;
                });
                d.shorts(T_SAMPLE_FORMAT, format);
                if (index == 0) {
                    geo(d);
                    String meta = metadata();
                    if (!meta.isEmpty()) {
                        d.text(T_GDAL_METADATA, meta);
                    }
                }
                if (noData != null) {
                    d.text(T_GDAL_NODATA, noDataText(noData));
                }
                return d;
            }
        }

        private long append(byte[] b) throws IOException {
            long at = temp.size();
            ByteBuffer buf = ByteBuffer.wrap(b);
            long p = at;
            while (buf.hasRemaining()) {
                p += temp.write(buf, p);
            }
            return at;
        }
    }

    private record Piece(long from, long count) { }

    private record Layout(List<IfdWriter> ifds, long[] ifdAt, byte[] ghost, long dataStart, long total, List<Piece> pieces) { }

    private static void write(FileChannel out, ByteBuffer b) throws IOException {
        while (b.hasRemaining()) {
            out.write(b);
        }
    }

    private static void read(FileChannel in, ByteBuffer b, long at) throws IOException {
        long p = at;
        while (b.hasRemaining()) {
            int n = in.read(b, p);
            if (n < 0) {
                throw new GeoTiffException("Zwischendatei zu kurz");
            }
            p += n;
        }
    }

    // ------------------------------------------------------------------ Lage und Angaben

    /** Lage und Koordinatensystem, wie GDAL sie schreibt. */
    private void geo(IfdWriter d) {
        if (transform == null && crs == null) {
            return;
        }
        boolean point = false;
        GeoKeys.Block keys = null;
        if (crs != null) {
            boolean same = like != null && like.keys != null && like.getCrs() == crs && like.getCrsSource().isEmpty();
            if (same) {
                point = like.isPixelIsPoint();
                keys = like.keys.block(point);
            } else {
                int vertical = like != null ? like.getVerticalEpsg() : 0;
                int verticalUnit = like != null ? verticalUnitCode(like.getVerticalUnit()) : 0;
                keys = GeoKeys.of(crs, vertical, verticalUnit);
                if (keys == null) {
                    warning = "Das Koordinatensystem „" + crs.getName() + "“ lässt sich in GeoTIFF nicht beschreiben und fehlt in der Datei";
                }
            }
        }
        if (transform != null) {
            double[] t = transform.clone();
            if (point) {
                t[0] += (t[1] + t[2]) / 2;
                t[3] += (t[4] + t[5]) / 2;
            }
            if (t[2] == 0 && t[4] == 0 && t[5] < 0) {
                d.doubles(T_PIXEL_SCALE, t[1], -t[5], 0);
                d.doubles(T_TIEPOINT, 0, 0, 0, t[0], t[3], 0);
            } else {
                d.doubles(T_TRANSFORM, t[1], t[2], 0, t[0], t[4], t[5], 0, t[3], 0, 0, 0, 0, 0, 0, 0, 1);
            }
        }
        if (keys != null) {
            d.shorts(T_GEO_KEYS, keys.directory());
            if (keys.doubles().length > 0) {
                d.doubles(T_GEO_DOUBLES, keys.doubles());
            }
            if (!keys.ascii().isEmpty()) {
                d.text(T_GEO_ASCII, keys.ascii());
            }
        }
    }

    private static int verticalUnitCode(String unit) {
        return switch (unit) {
            case "m" -> 9001;
            case "ft" -> 9002;
            case "ft (US)" -> 9003;
            default -> 0;
        };
    }

    private int[] colourMap() {
        int n = 1 << type.bits();
        int[] map = new int[3 * n];
        for (int i = 0; i < n && i < colours.length; i++) {
            int c = colours[i];
            map[i] = (c >> 16 & 0xFF) * 257;
            map[n + i] = (c >> 8 & 0xFF) * 257;
            map[2 * n + i] = (c & 0xFF) * 257;
        }
        return map;
    }

    /** Die Angaben je Band als XML, wie GDAL sie im Feld 42112 erwartet; leer, wenn es nichts zu sagen gibt. */
    private String metadata() {
        StringBuilder sb = new StringBuilder();
        for (int b = 0; b < bands; b++) {
            item(sb, "DESCRIPTION", b, "description", descriptions[b]);
            item(sb, "UNITTYPE", b, "unittype", units[b]);
            if (scales[b] != 1 || offsets[b] != 0) {
                item(sb, "SCALE", b, "scale", number(scales[b]));
                item(sb, "OFFSET", b, "offset", number(offsets[b]));
            }
        }
        return sb.isEmpty() ? "" : "<GDALMetadata>\n" + sb + "</GDALMetadata>\n";
    }

    private static void item(StringBuilder sb, String name, int band, String role, String value) {
        if (!value.isEmpty()) {
            sb.append("  <Item name=\"").append(name).append("\" sample=\"").append(band).append("\" role=\"").append(role).append("\">")
                    .append(escape(escape(value))).append("</Item>\n");
        }
    }

    /** Wie GDAL: Der Text wird zweimal maskiert, und GDAL nimmt beim Lesen beide Stufen wieder ab. */
    private static String escape(String s) {
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;");
    }

    /** Ein Wert für „keine Daten“ so, dass er beim Lesen genau derselbe ist. */
    static String noDataText(double v) {
        if (Double.isNaN(v)) {
            return "nan";
        }
        if (Double.isInfinite(v)) {
            return v > 0 ? "inf" : "-inf";
        }
        return number(v);
    }

    /** Ganze Zahlen ohne Exponent, auch große: GDAL liest NoData von 64-Bit-Ganzzahlen nur so. */
    private static String number(double v) {
        if (v == Math.rint(v) && Math.abs(v) < 0x1p63) {
            return String.valueOf((long) v);
        }
        return v == Math.rint(v) ? new java.math.BigDecimal(v).toPlainString() : String.valueOf(v);
    }

    // ------------------------------------------------------------------ Zahlen in Bytes

    /** Schreibt einen Wert im Zahlentyp der Datei, das niederwertige Byte zuerst; Ganzzahlen gerundet und begrenzt. */
    private void put(byte[] b, int at, double v) {
        long bits;
        if (type.kind() == CellType.Kind.FLOAT) {
            bits = switch (size) {
                case 2 -> Float.floatToFloat16((float) v) & 0xFFFFL;
                case 4 -> Float.floatToRawIntBits((float) v) & 0xFFFF_FFFFL;
                default -> Double.doubleToRawLongBits(v);
            };
        } else {
            double r = Math.max(type.min(), Math.min(type.max(), Math.floor(v + 0.5)));
            bits = type.bits() == 64 && type.kind() == CellType.Kind.UNSIGNED && r >= 0x1p63 ? (long) (r - 0x1p64) : (long) r;
        }
        for (int i = 0; i < size; i++) {
            b[at + i] = (byte) (bits >>> (8 * i));
        }
    }

    private double get(byte[] b, int at) {
        long bits = 0;
        for (int i = 0; i < size; i++) {
            bits |= (b[at + i] & 0xFFL) << (8 * i);
        }
        return switch (type.kind()) {
            case FLOAT -> size == 2 ? Float.float16ToFloat((short) bits) : size == 4 ? Float.intBitsToFloat((int) bits) : Double.longBitsToDouble(bits);
            case SIGNED -> (double) (bits << (64 - 8 * size) >> (64 - 8 * size));
            default -> size == 8 && bits < 0 ? bits + 0x1p64 : (double) bits;
        };
    }
}
